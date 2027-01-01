package main

import (
	"context"
	"crypto/rand"
	"crypto/sha256"
	"fmt"
	"os"
	"os/exec"
	"path/filepath"
	"strings"
	"sync"
	"time"
)

const idlePeriod = 20 * time.Minute

type sessionReply struct {
	SessionID string `json:"sessionId"`
}

type sessionManager struct {
	ctx        context.Context
	cancel     context.CancelFunc
	restricted bool
	root       string
	rootInfo   os.FileInfo
	launch     func(context.Context, string, string, string) (int, <-chan struct{}, error)

	directoryMu sync.Mutex
	directory   string

	// All phones and reconnects share one launch gate and one set of children.
	gate     sync.Mutex
	mu       sync.Mutex
	children map[string]*background
	receipts string
	bursts   []time.Time
	monitor  sync.Once
	wg       sync.WaitGroup
}

type background struct {
	pid                  int
	lastActive, lastSeen time.Time
	cancel               context.CancelFunc
}

func newSessionManager(parent context.Context, root string) *sessionManager {
	ctx, cancel := context.WithCancel(parent)
	m := &sessionManager{ctx: ctx, cancel: cancel, restricted: root != "", children: map[string]*background{}}
	if !filepath.IsAbs(root) {
		return m
	}
	canonical, err := filepath.EvalSymlinks(root)
	if err != nil {
		return m
	}
	st, err := os.Stat(canonical)
	if err != nil || !st.IsDir() {
		return m
	}
	m.root, m.rootInfo = canonical, st
	if base, err := os.UserConfigDir(); err == nil {
		m.receipts = filepath.Join(base, "Bivak Bridge", "requests")
	}
	if supportsPTY {
		m.launch = launchOMP
	}
	return m
}

func (m *sessionManager) enabled() bool {
	return m.ctx.Err() == nil && m.launch != nil && m.allowed(m.root) != ""
}

func (m *sessionManager) historyDir(ctx context.Context, invoke func(context.Context, ...string) ([]byte, error)) string {
	m.directoryMu.Lock()
	defer m.directoryMu.Unlock()
	if m.directory == "" {
		b, err := invoke(ctx, "config", "path")
		dir := strings.TrimSpace(string(b))
		if err != nil || !filepath.IsAbs(dir) || strings.ContainsAny(dir, "\r\n") {
			return ""
		}
		m.directory = filepath.Join(dir, "sessions")
	}
	return m.directory
}

func (m *sessionManager) stop() {
	m.cancel()
	m.gate.Lock()
	defer m.gate.Unlock()
	m.wg.Wait()
}

func (m *sessionManager) running(id string) bool {
	m.mu.Lock()
	defer m.mu.Unlock()
	return m.children[id] != nil
}

func (m *sessionManager) observe(id string, pid int, idle bool) {
	m.mu.Lock()
	defer m.mu.Unlock()
	if child := m.children[id]; child != nil && child.pid == pid {
		child.lastSeen = time.Now()
		if !idle {
			child.lastActive = child.lastSeen
		}
	}
}

func (m *sessionManager) reapIdle(since time.Time) {
	m.mu.Lock()
	defer m.mu.Unlock()
	for _, child := range m.children {
		// A failed Collab auto-start can leave a hidden interactive terminal
		// open indefinitely. Discard only launches that never published a room.
		failed := child.lastSeen.IsZero() && since.Sub(child.lastActive) > 90*time.Second
		// Once published, require a fresh registry snapshot confirming no
		// guests, pending approvals or running tools. Unknown is never idle.
		idle := !child.lastSeen.Before(since) && since.Sub(child.lastActive) > idlePeriod
		if failed || idle {
			child.cancel()
		}
	}
}

// Poll once per manager, regardless of how many phones and rooms are active.
// OMP's collab registry includes PID, participant count and current tool use.
func (r registry) monitorChildren() {
	m := r.manager
	defer m.wg.Done()
	timer := time.NewTicker(2 * time.Minute)
	defer timer.Stop()
	for {
		select {
		case <-m.ctx.Done():
			return
		case <-timer.C:
			m.mu.Lock()
			active := len(m.children) > 0
			m.mu.Unlock()
			if active {
				ctx, cancel := context.WithTimeout(m.ctx, 8*time.Second)
				since := time.Now()
				if _, err := r.sessions(ctx); err == nil {
					m.reapIdle(since)
				}
				cancel()
			}
		}
	}
}

// Throttle bursts across every paired phone, without a cap on active rooms.
func (m *sessionManager) permitStart() bool {
	now := time.Now()
	for len(m.bursts) > 0 && now.Sub(m.bursts[0]) >= time.Minute {
		m.bursts = m.bursts[1:]
	}
	if len(m.bursts) >= 6 {
		return false
	}
	m.bursts = append(m.bursts, now)
	return true
}

// A client-supplied UUID must never be passed to --session-id. OMP resolves
// existing UUIDs globally, including sessions outside the permitted project.
func freshSessionID() string {
	var b [16]byte
	rand.Read(b[:])
	b[6] = b[6]&15 | 64
	b[8] = b[8]&63 | 128
	return fmt.Sprintf("%x-%x-%x-%x-%x", b[:4], b[4:6], b[6:8], b[8:10], b[10:])
}

// A phone can retry a request after Bridge or the Mac has restarted.
// An exclusive receipt is persisted before launch; it contains only a UUID,
// not the project path, the operation id, credentials or conversation text.
func (m *sessionManager) receiptPath(key string) string {
	digest := sha256.Sum256([]byte(m.root + "\x00" + key))
	return filepath.Join(m.receipts, fmt.Sprintf("%x", digest))
}

func previousCreation(name string) (string, error) {
	st, err := os.Lstat(name)
	if os.IsNotExist(err) {
		return "", nil
	}
	if err != nil || !st.Mode().IsRegular() || st.Size() != 36 {
		return "", os.ErrInvalid
	}
	data, err := os.ReadFile(name)
	if err != nil || !sessionUUID.Match(data) {
		return "", os.ErrInvalid
	}
	return string(data), nil
}

func reserveCreation(name, id string) error {
	if err := os.MkdirAll(filepath.Dir(name), 0700); err != nil {
		return err
	}
	f, err := os.OpenFile(name, os.O_CREATE|os.O_EXCL|os.O_WRONLY, 0600)
	if err != nil {
		return err
	}
	_, err = f.WriteString(id)
	if err == nil {
		err = f.Sync()
	}
	if closeErr := f.Close(); err == nil {
		err = closeErr
	}
	if err != nil {
		os.Remove(name)
	}
	return err
}

func (r registry) openSession(ctx context.Context, q request) any {
	m := r.manager
	m.gate.Lock()
	defer m.gate.Unlock()
	if !m.enabled() || ctx.Err() != nil {
		return replyError{"unavailable"}
	}
	id, cwd, file := q.SessionID, m.root, ""
	receipt := ""
	if q.Op == "create" {
		if m.receipts == "" {
			return replyError{"unavailable"}
		}
		receipt = m.receiptPath(q.SessionID)
		prior, err := previousCreation(receipt)
		if err != nil {
			return replyError{"unavailable"}
		}
		if prior == "" {
			id = freshSessionID()
		} else {
			id = prior
			receipt = ""
		}
	}
	if m.running(id) {
		return sessionReply{id}
	}
	live, err := r.sessions(ctx)
	if err != nil {
		return replyError{"offline"}
	}
	for _, s := range live {
		if s.SessionID == id {
			return sessionReply{id}
		}
	}
	// A previous launch ended. Only explicit resume may reopen it.
	if q.Op == "create" && receipt == "" {
		return replyError{"stale"}
	}
	if q.Op == "resume" {
		for _, s := range r.history(ctx, live) {
			if s.SessionID == id {
				cwd, file = s.cwd, s.file
				break
			}
		}
		if file == "" {
			return replyError{"stale"}
		}
		busy, ok := r.leased(ctx, []string{id})
		if !ok {
			return replyError{"unavailable"}
		}
		if busy[id] {
			return replyError{"occupied"}
		}
	}

	if ctx.Err() != nil || !m.enabled() || m.allowed(cwd) != cwd {
		return replyError{"unavailable"}
	}
	if file != "" {
		saved, ok := m.readSaved(file)
		if !ok || saved.SessionID != id || saved.cwd != cwd {
			return replyError{"stale"}
		}
	}
	if !m.permitStart() {
		return replyError{"busy"}
	}
	if receipt != "" {
		if err := reserveCreation(receipt, id); err != nil {
			return replyError{"unavailable"}
		}
	}
	// OMP takes its own exclusive lease on open. The preflight above keeps a
	// file already owned by another terminal out of OMP's automatic fork path.
	child, cancel := context.WithCancel(m.ctx)
	pid, done, err := m.launch(child, id, cwd, file)
	if err != nil {
		cancel()
		if receipt != "" {
			os.Remove(receipt)
		}
		return replyError{"unavailable"}
	}

	proc := &background{pid: pid, cancel: cancel, lastActive: time.Now()}
	m.mu.Lock()
	m.children[id] = proc
	m.mu.Unlock()
	m.monitor.Do(func() { m.wg.Add(1); go r.monitorChildren() })
	m.wg.Add(1)
	go func() {
		defer m.wg.Done()
		<-done
		cancel()
		m.mu.Lock()
		if m.children[id] == proc {
			delete(m.children, id)
		}
		m.mu.Unlock()
	}()
	return sessionReply{id}
}

func launchOMP(ctx context.Context, id, cwd, file string) (int, <-chan struct{}, error) {
	// This overlay is private and process-scoped. Leave the user's saved
	// providers, approvals, global collab settings and main session intact.
	config, err := os.CreateTemp("", "bivak-omp-*.yml")
	if err != nil {
		return 0, nil, err
	}
	name := config.Name()
	_, err = config.WriteString("collab:\n  autoStart: control\n")
	closeErr := config.Close()
	if err == nil {
		err = closeErr
	}
	if err != nil {
		os.Remove(name)
		return 0, nil, err
	}
	args := []string{"--cwd", cwd, "--config", name, "--no-prewalk"}
	if file == "" {
		args = append(args, "--session-id", id)
	} else {
		args = append(args, "--resume", file)
	}
	cmd := exec.Command("omp", args...)
	cmd.Dir = cwd
	cmd.Env = append(cmd.Environ(), "TERM=xterm-256color")
	done, err := startPTY(ctx, cmd)
	if err != nil {
		os.Remove(name)
		return 0, nil, err
	}
	finished := make(chan struct{})
	go func() { <-done; os.Remove(name); close(finished) }()
	return cmd.Process.Pid, finished, nil
}
