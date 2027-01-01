package main

import (
	"context"
	"crypto/ecdh"
	"crypto/hkdf"
	"crypto/hmac"
	"crypto/rand"
	"crypto/sha256"
	"encoding/binary"
	"encoding/json"
	"fmt"
	"strings"
	"time"
)

// This address is a rendezvous point, never a source of keys or session IDs.
const desktopRelay = "https://relay.bivak.workers.dev"
const inviteTime = 2 * time.Minute

type desktopEvent map[string]any

type enrollment struct {
	ephemeral *ecdh.PrivateKey
	channel   pairing
	expires   time.Time
	send      func(desktopEvent)
	approval  chan string
	claimed   bool
	accepted  bool
	cancel    context.CancelFunc
}

func newEnrollment(name string, send func(desktopEvent), cancel context.CancelFunc) *enrollment {
	var salt [32]byte
	rand.Read(salt[:])
	secret, err := ecdh.P256().GenerateKey(rand.Reader)
	if err != nil {
		return nil
	}
	return &enrollment{ephemeral: secret, channel: pairing{2, desktopRelay, encoding.EncodeToString(salt[:]), name},
		expires: time.Now().Add(inviteTime), send: send, approval: make(chan string, 1), cancel: cancel}
}

func (e *enrollment) qr() desktopEvent {
	data, _ := json.Marshal(struct {
		pairing
		Public  string `json:"public"`
		Expires int64  `json:"expires"`
	}{e.channel, encoding.EncodeToString(e.ephemeral.PublicKey().Bytes()), e.expires.Unix()})
	return desktopEvent{"event": "qr", "code": "bivak://pair/v2#" + encoding.EncodeToString(data), "expires": e.expires.Unix()}
}

// Only the ephemeral public key, random channel secret and deadline go into
// the QR. A copy of the image alone cannot recover a paired device's key.
func (e *enrollment) respond(ctx context.Context, data []byte) any {
	var claim struct{ Op, Public, Label string }
	if e.claimed || time.Now().After(e.expires) || ctx.Err() != nil {
		return replyError{"expired"}
	}
	if json.Unmarshal(data, &claim) != nil || claim.Op != "claim" || len(claim.Public) != 87 || strings.TrimSpace(claim.Label) == "" || len([]rune(claim.Label)) > 48 || strings.IndexFunc(claim.Label, invalidLabel) >= 0 {
		return replyError{"invalid"}
	}
	raw, err := encoding.DecodeString(claim.Public)
	if err != nil {
		return replyError{"invalid"}
	}
	public, err := ecdh.P256().NewPublicKey(raw)
	if err != nil {
		return replyError{"invalid"}
	}
	shared, err := e.ephemeral.ECDH(public)
	if err != nil {
		return replyError{"invalid"}
	}
	salt, _ := encoding.DecodeString(e.channel.Key)
	derived, err := hkdf.Key(sha256.New, shared, salt, "bivak:pair:v2", 36)
	if err != nil {
		return replyError{"invalid"}
	}
	e.claimed = true
	pin := fmt.Sprintf("%06d", binary.BigEndian.Uint32(derived[32:])%1000000)
	e.send(desktopEvent{"event": "claim", "label": strings.TrimSpace(claim.Label), "key": encoding.EncodeToString(derived[:32]), "pin": pin})
	select {
	case <-ctx.Done():
		return replyError{"expired"}
	case approved := <-e.approval:
		if approved != pin || time.Now().After(e.expires) || ctx.Err() != nil {
			return replyError{"denied"}
		}
	}
	mac := hmac.New(sha256.New, derived[:32])
	mac.Write([]byte("bivak:approved:v2"))
	e.accepted = true
	return map[string]any{"approved": true, "proof": encoding.EncodeToString(mac.Sum(nil))}
}

func (e *enrollment) sent() bool {
	if !e.claimed {
		return false
	}
	if e.accepted {
		e.send(desktopEvent{"event": "paired"})
	} else {
		e.send(desktopEvent{"event": "error", "reason": "denied"})
	}
	e.cancel()
	return true
}

func (e *enrollment) run(ctx context.Context) {
	live, done := context.WithDeadline(ctx, e.expires)
	defer done()
	// Keep the QR hidden until the Worker is listening on this channel.
	ready := false
	_ = serveWithStatus(live, e.channel, e, func() bool { return live.Err() == nil }, func(state string) {
		if state == "online" && !ready {
			ready = true
			e.send(e.qr())
		}
		if state == "offline" && (!ready || e.claimed) {
			done()
		}
	})
	if ctx.Err() == nil {
		reason := "offline"
		if time.Now().After(e.expires) {
			reason = "expired"
		}
		e.send(desktopEvent{"event": "error", "reason": reason})
	}
}
