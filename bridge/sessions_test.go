package main

import (
	"context"
	"encoding/json"
	"fmt"
	"os"
	"path/filepath"
	"strings"
	"sync"
	"sync/atomic"
	"testing"
	"time"
)

type syntheticOMP struct {
	root, agent   string
	hosts, leases string
	count         atomic.Int32
	started       savedSession
	reg           registry
}

func simulatedOMP(t *testing.T) *syntheticOMP {
	t.Helper()
	dir, err := filepath.EvalSymlinks(t.TempDir())
	if err != nil {
		t.Fatal(err)
	}
	o := &syntheticOMP{root: filepath.Join(dir, "project"), agent: filepath.Join(dir, "agent"), hosts: `{"version":1,"hosts":[]}`, leases: `{"held":[],"unknown":[]}`}
	if err := os.Mkdir(o.root, 0700); err != nil {
		t.Fatal(err)
	}
	m := newSessionManager(t.Context(), o.root)
	m.receipts = t.TempDir()
	t.Cleanup(m.stop)
	m.launch = func(ctx context.Context, id, dir, file string) (int, <-chan struct{}, error) {
		o.started = savedSession{historyRow: historyRow{SessionID: id}, cwd: dir, file: file}
		return 100 + int(o.count.Add(1)), ctx.Done(), nil
	}
	o.reg = registry{name: "Mac", control: true, manager: m, invoke: func(_ context.Context, args ...string) ([]byte, error) {
		switch strings.Join(args, " ") {
		case "config path":
			return []byte(o.agent + "\n"), nil
		case "collab list --json":
			return []byte(o.hosts), nil
		}
		if len(args) > 4 && strings.Join(args[:4], " ") == "session lease --json --" {
			return []byte(o.leases), nil
		}
		return nil, fmt.Errorf("unexpected CLI operation")
	}}
	return o
}

func (o *syntheticOMP) record(t *testing.T, group, id, dir, extra string) string {
	t.Helper()
	base := filepath.Join(o.agent, "sessions", group)
	if err := os.MkdirAll(base, 0700); err != nil {
		t.Fatal(err)
	}
	file := filepath.Join(base, "time_"+id+".jsonl")
	data := fmt.Sprintf(`{"type":"title","v":1,"title":"Chat","pad":" "}
{"type":"session","version":3,"id":%q,"cwd":%q%s}
{"type":"model_change","model":"provider/model"}
{"type":"message","message":{"role":"user","content":"Never forward message text"}}
`, id, dir, extra)
	if err := os.WriteFile(file, []byte(data), 0600); err != nil {
		t.Fatal(err)
	}
	return file
}

func operation(op, id string, offset int64) []byte {
	return []byte(fmt.Sprintf(`{"op":%q,"sessionId":%q,"at":%d,"cwd":"/","argv":["--auto-approve"]}`, op, id, time.Now().Unix()+offset))
}

func TestSessionPermissions(t *testing.T) {
	o := simulatedOMP(t)
	id := freshSessionID()
	for _, tc := range []struct {
		op, id  string
		delta   int64
		control bool
		want    string
	}{
		{"create", id, -100, true, "stale"},
		{"resume", id, 100, true, "stale"},
		{"create", id, 0, false, "denied"},
		{"resume", id, 0, false, "denied"},
		{"resume", "--help", 0, true, "invalid"},
		{"create", "../../foo", 0, true, "invalid"},
		{"resume", id, 0, true, "stale"},
	} {
		r := o.reg
		r.control = tc.control
		if got := r.respond(t.Context(), operation(tc.op, tc.id, tc.delta)); got != (replyError{tc.want}) {
			t.Errorf("%v => %v", tc, got)
		}
	}
	for _, root := range []string{"", "relative", filepath.Join(o.root, "missing")} {
		r := o.reg
		r.manager = newSessionManager(t.Context(), root)
		if got := r.respond(t.Context(), operation("create", id, 0)); got != (replyError{"denied"}) {
			t.Errorf("unavailable root => %v", got)
		}
		r.manager.stop()
	}
	if o.count.Load() != 0 {
		t.Fatal("launched without authorization")
	}
}

func TestSessionHistoryAndResume(t *testing.T) {
	o := simulatedOMP(t)
	id, live, external := freshSessionID(), freshSessionID(), freshSessionID()
	original := o.record(t, "group", id, o.root, "")
	o.record(t, "group", live, o.root, "")
	o.record(t, "group", external, o.agent, "")
	o.record(t, "group", freshSessionID(), o.root, fmt.Sprintf(`,"additionalDirectories":[%q]`, o.agent))
	o.record(t, "group/nested", freshSessionID(), o.root, "")
	o.record(t, "group", freshSessionID(), o.root, `,"origin":"chrome"`)
	escape := filepath.Join(o.root, "escape")
	if err := os.Symlink(o.agent, escape); err == nil {
		o.record(t, "group", freshSessionID(), escape, "")
	}
	host := fmt.Sprintf(`{"instanceId":"12345678","generation":1,"sessionId":%q,"cwd":%q,"access":"control","relayConnected":true}`, live, o.root)
	foreign := fmt.Sprintf(`{"instanceId":"12345679","generation":1,"sessionId":%q,"cwd":%q,"access":"control","relayConnected":true}`, external, o.agent)
	o.hosts = fmt.Sprintf(`{"version":1,"hosts":[%s,%s,%s]}`, host, host, foreign)
	list := []byte(`{"op":"list"}`)
	got := o.reg.respond(t.Context(), list).(catalog)
	want := historyRow{id, "Chat", "project", "provider/model", false}
	if !got.CanCreate || got.Project != "project" || len(got.Sessions) != 1 || got.Sessions[0].SessionID != live || len(got.History) != 1 || got.History[0] != want {
		t.Fatalf("bad catalog: %+v", got)
	}
	data, _ := json.Marshal(got)
	if strings.Contains(string(data), o.root) || strings.Contains(string(data), "Never forward") {
		t.Fatal("history leaked content or path")
	}
	viewer := o.reg
	viewer.control = false
	view := viewer.respond(t.Context(), list).(catalog)
	if view.CanCreate || len(view.History) != 0 || view.Project != "" || view.Sessions[0].Access != "view" {
		t.Fatal("exposed history to viewer")
	}
	resume := func(id string) any { return o.reg.respond(t.Context(), operation("resume", id, 0)) }
	if result := resume(external); result != (replyError{"stale"}) {
		t.Fatal("outside workspace", result)
	}
	if result := resume(live); result != (sessionReply{live}) {
		t.Fatal("existing room", result)
	}
	for _, leases := range []string{fmt.Sprintf(`{"held":[%q],"unknown":[]}`, id), fmt.Sprintf(`{"held":[],"unknown":[%q]}`, id)} {
		o.leases = leases
		if result := resume(id); result != (replyError{"occupied"}) {
			t.Fatal("ownership check", result)
		}
		if !o.reg.respond(t.Context(), list).(catalog).History[0].Busy {
			t.Fatal("busy state missing")
		}
	}
	o.leases = "{}"
	if result := resume(id); result != (replyError{"unavailable"}) {
		t.Fatal("unknown lease", result)
	}
	if o.count.Load() != 0 {
		t.Fatal("launched a duplicate or ineligible session")
	}
	o.leases = `{"held":[],"unknown":[]}`
	for i := 0; i < 2; i++ {
		if result := resume(id); result != (sessionReply{id}) {
			t.Fatal("failed to resume", result)
		}
	}
	if o.count.Load() != 1 || o.started.file != original || o.started.cwd != o.root || o.started.SessionID != id {
		t.Fatal("wrong session launched")
	}
}

func TestSessionCreateIsIdempotent(t *testing.T) {
	o := simulatedOMP(t)
	id := freshSessionID()
	o.record(t, "external", id, o.agent, "")
	req := operation("create", id, 0)
	var wg sync.WaitGroup
	results := make(chan any, 20)
	for i := 0; i < 20; i++ {
		wg.Go(func() { results <- o.reg.respond(t.Context(), req) })
	}
	wg.Wait()
	close(results)
	if o.count.Load() != 1 || !sessionUUID.MatchString(o.started.SessionID) || o.started.SessionID == id || o.started.file != "" || o.started.cwd != o.root {
		t.Fatal("create was not isolated")
	}
	for v := range results {
		if v != (sessionReply{o.started.SessionID}) {
			t.Fatal("idempotency", v)
		}
	}
	for i := 0; i < 5; i++ {
		if _, ok := o.reg.respond(t.Context(), operation("create", freshSessionID(), 0)).(sessionReply); !ok {
			t.Fatal("premature throttling")
		}
	}
	if result := o.reg.respond(t.Context(), operation("create", freshSessionID(), 0)); result != (replyError{"busy"}) {
		t.Fatal("unthrottled launches", result)
	}
	o.reg.manager.stop()
	if len(o.reg.manager.children) != 0 {
		t.Fatal("orphaned background session")
	}
	if result := o.reg.respond(t.Context(), req); result != (replyError{"denied"}) {
		t.Fatal("revocation", result)
	}
}

func TestBoundedCatalog(t *testing.T) {
	o := simulatedOMP(t)
	var hosts []string
	for i := 0; i < 200; i++ {
		hosts = append(hosts, fmt.Sprintf(`{"instanceId":"%08d","generation":1,"sessionId":%q,"sessionName":%q,"cwd":%q,"access":"control","relayConnected":true}`, i, freshSessionID(), strings.Repeat("<", 128), o.root))
	}
	o.hosts = `{"version":1,"hosts":[` + strings.Join(hosts, ",") + `]}`
	v := o.reg.respond(t.Context(), []byte(`{"op":"list"}`)).(catalog)
	b, err := json.Marshal(v)
	if err != nil || len(b) > 70*1024 || len(v.Sessions) == 0 {
		t.Fatalf("invalid catalog size %d", len(b))
	}
}

func TestSessionCreateReplayAfterRestart(t *testing.T) {
	o := simulatedOMP(t)
	key := freshSessionID()
	req := operation("create", key, 0)
	first := o.reg.respond(t.Context(), req).(sessionReply)
	old := o.reg.manager
	old.stop()
	m := newSessionManager(t.Context(), o.root)
	t.Cleanup(m.stop)
	m.receipts = old.receipts
	m.launch = old.launch
	o.reg.manager = m
	if result := o.reg.respond(t.Context(), req); result != (replyError{"stale"}) {
		t.Fatal("replayed after restart", result)
	}
	o.hosts = fmt.Sprintf(`{"version":1,"hosts":[{"instanceId":"12345678","generation":1,"sessionId":%q,"cwd":%q,"access":"control","relayConnected":true}]}`, first.SessionID, o.root)
	if result := o.reg.respond(t.Context(), operation("create", key, 0)); result != first {
		t.Fatal("did not return existing room", result)
	}
	if o.count.Load() != 1 {
		t.Fatal("replayed create opened another session")
	}
}

func TestSessionIdlePolicy(t *testing.T) {
	for _, tc := range []struct {
		name             string
		seen, idle, stop bool
	}{
		{"no registration", false, false, true},
		{"active", true, false, false},
		{"known idle", true, true, true},
	} {
		t.Run(tc.name, func(t *testing.T) {
			o := simulatedOMP(t)
			m := o.reg.manager
			ctx, cancel := context.WithCancel(t.Context())
			defer cancel()
			m.children["room"] = &background{pid: 123, lastActive: time.Now().Add(-time.Hour), cancel: cancel}
			since := time.Now()
			if tc.seen {
				m.observe("room", 123, tc.idle)
			}
			m.reapIdle(since)
			if (ctx.Err() != nil) != tc.stop {
				t.Fatal("incorrect idle action")
			}
		})
	}
}
