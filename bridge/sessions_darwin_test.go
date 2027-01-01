package main

import (
	"context"
	"os"
	"path/filepath"
	"strings"
	"testing"
	"time"
)

// Stand-in executable only. This exercises the real macOS PTY without reading
// the developer's OMP account or starting a network connection.
func TestBackgroundTerminal(t *testing.T) {
	dir := t.TempDir()
	t.Setenv("HOME", dir)
	t.Setenv("PATH", dir+":/usr/bin:/bin")
	t.Setenv("TMPDIR", dir)
	marker := filepath.Join(dir, "ready")
	script := `#!/bin/sh
set -eu
test -t 0 && test -t 1 && test -t 2 || exit 1
test "$1" = --cwd && test "$2" = "$HOME" || exit 2
test "$3" = --config && grep -q 'autoStart: control' "$4" || exit 3
test "$5" = --no-prewalk && test "$6" = --session-id && test "$7" = a || exit 4
printf '%s' "$4" > "$HOME/ready"
exec cat
`
	if err := os.WriteFile(filepath.Join(dir, "omp"), []byte(script), 0700); err != nil {
		t.Fatal(err)
	}
	ctx, cancel := context.WithCancel(t.Context())
	defer cancel()
	_, done, err := launchOMP(ctx, "a", dir, "")
	if err != nil {
		t.Fatal(err)
	}
	var path string
	deadline := time.After(5 * time.Second)
	for path == "" {
		select {
		case <-done:
			t.Fatal("unexpected PTY exit")
		case <-deadline:
			t.Fatal("no PTY start")
		case <-time.After(10 * time.Millisecond):
			b, _ := os.ReadFile(marker)
			path = strings.TrimSpace(string(b))
		}
	}
	if st, err := os.Stat(path); err != nil || st.Mode().Perm() != 0600 {
		t.Fatal("overlay not private")
	}
	cancel()
	select {
	case <-done:
	case <-time.After(5 * time.Second):
		t.Fatal("PTY did not shut down")
	}
	if _, err := os.Stat(path); !os.IsNotExist(err) {
		t.Fatal("overlay left behind")
	}
}
