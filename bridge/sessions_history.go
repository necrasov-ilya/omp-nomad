package main

import (
	"bufio"
	"context"
	"encoding/json"
	"os"
	"path/filepath"
	"regexp"
	"sort"
	"strings"
	"time"
)

// OMP mints UUIDv7s. The phone's idempotency keys are UUIDv4s.
var sessionUUID = regexp.MustCompile(`^[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12}$`)

type historyRow struct {
	SessionID string `json:"sessionId"`
	Title     string `json:"title"`
	Project   string `json:"project"`
	Model     string `json:"model"`
	Busy      bool   `json:"busy"`
}

type catalog struct {
	listing
	History   []historyRow `json:"history"`
	Project   string       `json:"project"`
	CanCreate bool         `json:"canCreate"`
}

type savedSession struct {
	historyRow
	cwd, file string
}

// Only the desktop can choose the workspace. Recheck the authorized directory
// by identity as well as by name in case it was moved or a symlink replaced it.
func (m *sessionManager) allowed(dir string) string {
	if m.root == "" || !filepath.IsAbs(dir) {
		return ""
	}
	root, err := os.Stat(m.root)
	if err != nil || !os.SameFile(root, m.rootInfo) {
		return ""
	}
	resolved, err := filepath.EvalSymlinks(dir)
	if err != nil {
		return ""
	}
	rel, err := filepath.Rel(m.root, resolved)
	if err != nil || !filepath.IsLocal(rel) {
		return ""
	}
	st, err := os.Stat(resolved)
	if err != nil || !st.IsDir() {
		return ""
	}
	return resolved
}

// Read just OMP's title/header records and the initial model marker, never
// messages. New versions prepend a fixed-size title slot to the session header.
func (m *sessionManager) readSaved(file string) (savedSession, bool) {
	info, err := os.Lstat(file)
	if err != nil || !info.Mode().IsRegular() {
		return savedSession{}, false
	}
	f, err := os.Open(file)
	if err != nil {
		return savedSession{}, false
	}
	defer f.Close()
	current, err := f.Stat()
	if err != nil || !os.SameFile(current, info) {
		return savedSession{}, false
	}
	var row savedSession
	row.file = file

	reader := bufio.NewReaderSize(f, 8192)
	for i := 0; i < 8; i++ {
		line, err := reader.ReadSlice('\n')
		if err != nil {
			break
		}
		var entry struct {
			Type, Title, ID, CWD, Origin, Model, Role string
			AdditionalDirectories                     []string
		}
		if json.Unmarshal(line, &entry) != nil {
			break
		}
		if i == 0 && entry.Type == "title" {
			row.Title = label(entry.Title)
			continue
		}
		if row.SessionID == "" {
			if entry.Type != "session" || entry.Origin != "" || !sessionUUID.MatchString(entry.ID) || !strings.HasSuffix(file, "_"+entry.ID+".jsonl") {
				break
			}
			row.cwd = m.allowed(entry.CWD)
			if row.cwd == "" {
				break
			}
			for _, extra := range entry.AdditionalDirectories {
				if m.allowed(extra) == "" {
					return savedSession{}, false
				}
			}
			row.SessionID = entry.ID
			row.Project = label(filepath.Base(row.cwd))
			if row.Title == "" {
				row.Title = label(entry.Title)
			}
			continue
		}
		if entry.Type == "message" {
			break
		}
		if entry.Type == "model_change" && (entry.Role == "" || entry.Role == "default") {
			row.Model = label(entry.Model)
			break
		}
	}
	return row, row.SessionID != ""
}

// OMP's config path honours custom agent directories. Never accept a transcript
// path from a request, or descend into nested task/artifact directories.
func (r registry) history(ctx context.Context, live []session) []savedSession {
	m := r.manager
	dir := m.historyDir(ctx, r.invoke)
	if dir == "" {
		return nil
	}
	groups, err := os.ReadDir(dir)
	if err != nil {
		return nil
	}
	skip := make(map[string]bool, len(live))
	for _, s := range live {
		skip[s.SessionID] = true
	}
	type candidate struct {
		file     string
		modified time.Time
	}
	var records []candidate
	for _, g := range groups {
		if !g.IsDir() {
			continue
		}
		group := filepath.Join(dir, g.Name())
		entries, err := os.ReadDir(group)
		if err != nil {
			continue
		}
		for _, e := range entries {
			if ctx.Err() != nil {
				return nil
			}
			if !e.Type().IsRegular() || !strings.HasSuffix(e.Name(), ".jsonl") {
				continue
			}
			if st, err := e.Info(); err == nil && st.Mode().IsRegular() {
				records = append(records, candidate{filepath.Join(group, e.Name()), st.ModTime()})
			}
		}
	}
	sort.SliceStable(records, func(i, j int) bool { return records[i].modified.After(records[j].modified) })
	// Read the newest files first. The number of old transcripts can grow
	// without bound, but only the most recent 50 distinct rows are needed.
	latest := make([]savedSession, 0, 50)
	for _, item := range records {
		if ctx.Err() != nil {
			return nil
		}
		record, ok := m.readSaved(item.file)
		if !ok || skip[record.SessionID] {
			continue
		}
		skip[record.SessionID] = true
		latest = append(latest, record)
		if len(latest) == 50 {
			break
		}
	}
	return latest
}

// Ask OMP for ownership rather than guessing from mtimes, PIDs or lsof. An
// absent or incompatible lease API must never be treated as "safe to write".
func (r registry) leased(ctx context.Context, ids []string) (map[string]bool, bool) {
	if len(ids) == 0 {
		return nil, true
	}
	raw, err := r.invoke(ctx, append([]string{"session", "lease", "--json", "--"}, ids...)...)
	var v struct{ Held, Unknown []string }
	if err != nil || json.Unmarshal(raw, &v) != nil || v.Held == nil || v.Unknown == nil {
		return nil, false
	}
	busy := make(map[string]bool)
	for _, id := range append(v.Held, v.Unknown...) {
		busy[id] = true
	}
	return busy, true
}

func (r registry) catalog(ctx context.Context, live []session) catalog {
	m := r.manager
	out := catalog{listing: listing{r.name, []session{}}, History: []historyRow{}}
	out.CanCreate = r.control && m.enabled()
	if out.CanCreate {
		out.Project = label(filepath.Base(m.root))
	}
	// Leave headroom for protocol changes and charge escaped JSON bytes.
	header, _ := json.Marshal(out)
	remaining := 69*1024 - len(header)
	fits := func(v any) bool {
		b, _ := json.Marshal(v)
		remaining -= len(b) + 1
		return remaining >= 0
	}
	for _, s := range live {
		if !fits(s) {
			break
		}
		out.Sessions = append(out.Sessions, s)
	}
	if !out.CanCreate || remaining <= 0 {
		return out
	}
	saved := r.history(ctx, live)
	ids := make([]string, len(saved))
	for i, s := range saved {
		ids[i] = s.SessionID
	}
	busy, ok := r.leased(ctx, ids)
	for _, s := range saved {
		s.Busy = !ok || busy[s.SessionID] || m.running(s.SessionID)
		if !fits(s.historyRow) {
			break
		}
		out.History = append(out.History, s.historyRow)
	}
	return out
}
