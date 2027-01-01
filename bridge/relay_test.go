package main

import (
	"bufio"
	"context"
	"errors"
	"net"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
	"time"

	"github.com/coder/websocket"
)

// Synthetic v1 cross-platform vectors. Key bytes 0..31, request ID 16..31,
// request IV 32..43. Production nonces and IVs are generated randomly.
const (
	testKey    = "AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8"
	testAuth   = "Bearer Yw3NKWbEM2aRElRIu7JbT_QSpJxzLbLIq8G4WBvXEN0"
	testNonce  = "EBESExQVFhcYGRobHB0eHw"
	testFrame  = testNonce + ".ICEiIyQlJicoKSorqRjJAE6iOGJzDzbsvOLr6teemU6RCDRbd8k3_9E"
	testAnswer = testNonce + ".LC0uLzAxMjM0NTY3Kd9Ldw_0xvYUhfyFeYwFc_cmCr8DFlTGOgbhviH-xf9xtiwyjhixnl7XUtb4YIYz"
)

func emptyList(context.Context, ...string) ([]byte, error) {
	return []byte(`{"version":1,"hosts":[]}`), nil
}

func assertAnswer(t *testing.T, frame string) {
	t.Helper()
	wire, err := newProtocol(pairing{Key: testKey})
	if err != nil {
		t.Fatal(err)
	}
	nonce, b64, ok := strings.Cut(frame, ".")
	if !ok || nonce != testNonce || len(frame) >= 96<<10 {
		t.Fatal("invalid reply envelope")
	}
	payload, err := encoding.DecodeString(b64)
	if err != nil {
		t.Fatal(err)
	}
	data, err := wire.cipher.Open(nil, nil, payload, []byte("bivak:1:a:"+nonce))
	if err != nil || string(data) != `{"name":"MacBook","sessions":[]}` {
		t.Fatal("invalid reply")
	}
}

func TestProtocol(t *testing.T) {
	wire, err := newProtocol(pairing{Key: testKey})
	if err != nil || wire.auth != testAuth {
		t.Fatal("invalid channel")
	}
	r := registry{name: "MacBook", invoke: emptyList}
	for _, bad := range []string{"", "wrong", "A" + testFrame[1:], testFrame[:len(testFrame)-1] + "A", testAnswer, strings.Repeat("x", 4097)} {
		if wire.answer(t.Context(), r, bad) != "" {
			t.Fatal("invalid frame accepted")
		}
	}
	assertAnswer(t, testAnswer)
	assertAnswer(t, wire.answer(t.Context(), r, testFrame))
	if wire.answer(t.Context(), r, testFrame) != "" {
		t.Fatal("replay accepted")
	}
}

// Exercise two real WebSocket connections without exposing a port.
type socketRecorder struct {
	*httptest.ResponseRecorder
	conn net.Conn
}

func (s socketRecorder) Hijack() (net.Conn, *bufio.ReadWriter, error) {
	return s.conn, bufio.NewReadWriter(bufio.NewReader(s.conn), bufio.NewWriter(s.conn)), nil
}

type memoryRelay chan *websocket.Conn

func (m memoryRelay) RoundTrip(req *http.Request) (*http.Response, error) {
	if req.URL.String() != "https://test.invalid/v1/desktop" || req.Header.Get("Authorization") != testAuth {
		return nil, errors.New("bad handshake")
	}
	desktop, peer := net.Pipe()
	rec := socketRecorder{httptest.NewRecorder(), peer}
	remote, err := websocket.Accept(rec, req, nil)
	if err != nil {
		return nil, err
	}
	resp := rec.Result()
	resp.Body = desktop
	m <- remote
	return resp, nil
}

func TestReconnect(t *testing.T) {
	ctx, cancel := context.WithTimeout(t.Context(), 5*time.Second)
	defer cancel()
	relay := make(memoryRelay, 2)
	relayClient.Transport = relay
	defer func() { relayClient.Transport = nil }()
	p := pairing{Key: testKey, URL: "https://test.invalid"}
	done := make(chan error, 1)
	go func() {
		done <- serve(ctx, p, registry{name: "MacBook", invoke: emptyList}, func() bool { return true })
	}()
	for i := range 2 {
		select {
		case c := <-relay:
			if i == 0 {
				c.CloseNow()
				continue
			}
			defer c.CloseNow()
			if err := c.Write(ctx, websocket.MessageText, []byte(testFrame)); err != nil {
				t.Fatal(err)
			}
			typ, msg, err := c.Read(ctx)
			if err != nil || typ != websocket.MessageText {
				t.Fatalf("bad frame: %v", err)
			}
			assertAnswer(t, string(msg))
		case <-ctx.Done():
			t.Fatal("expected a connection")
		}
	}
	cancel()
	select {
	case err := <-done:
		if err != nil {
			t.Fatal(err)
		}
	case <-time.After(2 * time.Second):
		t.Fatal("bridge did not stop")
	}
}
