package main

import (
	"bufio"
	"context"
	"encoding/json"
	"io"
	"os/exec"
	"path/filepath"
	"strings"
	"sync"
	"time"
)

type phone struct {
	ID, Key, Name string
	Control       bool
}
type desktopCommand struct {
	Op, Root, Name, Pin string
	Devices             []phone
}
type clientWorker struct {
	phone
	ready  chan struct{}
	cancel context.CancelFunc
}
type workstation struct {
	ctx     context.Context
	manager *sessionManager
	root    string
	clients map[string]*clientWorker
	output  func(desktopEvent)
	workers sync.WaitGroup
}

func (w *workstation) stop() {
	for _, c := range w.clients {
		c.cancel()
	}
	if w.manager != nil {
		w.manager.stop()
	}
	w.workers.Wait()
}

func (w *workstation) configure(c desktopCommand) bool {
	if len(c.Devices) > 64 || c.Root != "" && !filepath.IsAbs(c.Root) {
		return false
	}
	next := map[string]phone{}
	keys := map[string]bool{}
	for _, d := range c.Devices {
		p := pairing{2, desktopRelay, d.Key, d.Name}
		if d.ID == "" || len(d.ID) > 128 || next[d.ID].ID != "" || keys[d.Key] || !p.valid() {
			return false
		}
		next[d.ID] = d
		keys[d.Key] = true
	}
	// No session started by Bridge should retain a previous controller when
	// the allowed directory or its write access changes. Manual rooms belong to OMP.
	reset := w.root != c.Root || w.manager == nil
	for id, prior := range w.clients {
		if d := next[id]; prior.Control && (!d.Control || prior.Key != d.Key) {
			reset = true
		}
	}
	for id, prior := range w.clients {
		if reset || next[id] != prior.phone {
			prior.cancel()
			delete(w.clients, id)
		}
	}
	if reset {
		if w.manager != nil {
			w.manager.stop()
		}
		w.root = c.Root
		w.manager = newSessionManager(w.ctx, c.Root)
	}
	for id, d := range next {
		if w.clients[id] != nil {
			continue
		}
		ctx, cancel := context.WithCancel(w.ctx)
		ready := make(chan struct{})
		w.clients[id] = &clientWorker{d, ready, cancel}
		r := registry{name: d.Name, control: d.Control, manager: w.manager, invoke: runOMP}
		w.workers.Go(func() {
			var online sync.Once
			status := func(state string) {
				if state == "online" {
					online.Do(func() { close(ready) })
				}
				if ctx.Err() == nil {
					w.output(desktopEvent{"event": "status", "id": id, "state": state})
				}
			}
			status("connecting")
			_ = serveWithStatus(ctx, pairing{2, desktopRelay, d.Key, d.Name}, r, func() bool { return ctx.Err() == nil }, status)
			status("offline")
		})
	}
	return true
}

// Desktop mode is a private pipe to the menu bar app. No local TCP listener,
// arguments, configuration file, diagnostic message or log contains a device key.
func desktop(parent context.Context, input io.Reader, output io.Writer) error {
	ctx, cancel := context.WithCancel(parent)
	var lock sync.Mutex
	enc := json.NewEncoder(output)
	emit := func(e desktopEvent) {
		lock.Lock()
		defer lock.Unlock()
		if enc.Encode(e) != nil {
			cancel()
		}
	}
	w := &workstation{ctx: ctx, clients: make(map[string]*clientWorker), output: emit}
	defer w.stop()
	defer cancel()
	commands := make(chan desktopCommand)
	go func() {
		defer close(commands)
		sc := bufio.NewScanner(input)
		for sc.Scan() {
			var c desktopCommand
			if json.Unmarshal(sc.Bytes(), &c) != nil {
				c = desktopCommand{}
			}
			select {
			case commands <- c:
			case <-ctx.Done():
				return
			}
		}
	}()
	type signal struct {
		origin *enrollment
		event  desktopEvent
	}
	events := make(chan signal)
	var current *enrollment
	var pending, pin string
	var proposal *desktopCommand
	var candidate *clientWorker
	clear := func() {
		if current != nil {
			current.cancel()
		}
		current = nil
		if candidate != nil && w.clients[candidate.ID] == candidate {
			candidate.cancel()
			delete(w.clients, candidate.ID)
		}
		candidate = nil
		proposal = nil
		pending = ""
		pin = ""
	}
	defer clear()
	fail := func(reason string) { clear(); emit(desktopEvent{"event": "error", "reason": reason}) }
	_, err := exec.LookPath("omp")
	emit(desktopEvent{"event": "ready", "omp": err == nil})
	for {
		select {
		case <-ctx.Done():
			return nil
		case s := <-events:
			if s.origin != current {
				continue
			}
			switch s.event["event"] {
			case "claim":
				pending = s.event["key"].(string)
				pin = s.event["pin"].(string)
			case "paired":
				candidate = nil
				clear()
			case "error":
				clear()
			}
			emit(s.event)
		case c, ok := <-commands:
			if !ok {
				return nil
			}
			switch c.Op {
			case "configure":
				if pending != "" {
					proposal = nil
					for _, d := range c.Devices {
						if d.Key == pending {
							proposal = &c
							break
						}
					}
					if proposal != nil {
						continue
					}
				}
				if !w.configure(c) {
					fail("config")
				}
			case "pair":
				clear()
				name := strings.TrimSpace(c.Name)
				if name == "" || len([]rune(name)) > 48 || strings.IndexFunc(name, invalidLabel) >= 0 {
					fail("config")
					continue
				}
				active, stop := context.WithCancel(ctx)
				var invite *enrollment
				invite = newEnrollment(name, func(event desktopEvent) {
					select {
					case events <- signal{invite, event}:
					case <-active.Done():
					}
				}, stop)
				if invite == nil {
					stop()
					fail("config")
					continue
				}
				current = invite
				w.workers.Go(func() { invite.run(active) })
			case "cancel":
				clear()
			case "approve":
				if current == nil || proposal == nil || pending == "" || pin != c.Pin || time.Now().After(current.expires) || candidate != nil {
					fail("denied")
					continue
				}
				if !w.configure(*proposal) {
					fail("config")
					continue
				}
				for _, client := range w.clients {
					if client.Key == pending {
						candidate = client
					}
				}
				if candidate == nil {
					fail("config")
					continue
				}
				// Respond only when the permanent channel already accepts requests.
				target, invite := candidate, current
				w.workers.Go(func() {
					select {
					case <-ctx.Done():
						return
					case <-target.ready:
						invite.approval <- c.Pin
					case <-time.After(16 * time.Second):
						invite.approval <- ""
					}
				})
			default:
				fail("config")
			}
		}
	}
}
