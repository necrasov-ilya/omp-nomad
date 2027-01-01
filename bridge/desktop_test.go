package main

import (
	"bufio"
	"context"
	"encoding/json"
	"io"
	"net"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
	"time"

	"github.com/coder/websocket"
)

type testChannel struct {
	auth string
	peer *websocket.Conn
}
type testSwitch chan testChannel

func (s testSwitch) RoundTrip(req *http.Request) (*http.Response, error) {
	app, relay := net.Pipe()
	rec := socketRecorder{httptest.NewRecorder(), relay}
	remote, err := websocket.Accept(rec, req, nil)
	if err != nil {
		return nil, err
	}
	resp := rec.Result()
	resp.Body = app
	s <- testChannel{req.Header.Get("Authorization"), remote}
	return resp, nil
}

func TestMenuBarPairAndRevoke(t *testing.T) {
	ctx, cancel := context.WithTimeout(t.Context(), 8*time.Second)
	defer cancel()
	connections := make(testSwitch, 8)
	relayClient.Transport = connections
	defer func() { relayClient.Transport = nil }()
	input, commands := io.Pipe()
	events, output := io.Pipe()
	done := make(chan error, 1)
	go func() { done <- desktop(ctx, input, output); output.Close() }()
	defer func() {
		commands.Close()
		events.Close()
		cancel()
		if err := <-done; err != nil {
			t.Error(err)
		}
	}()
	scanner := bufio.NewScanner(events)
	read := func(want string) desktopEvent {
		for scanner.Scan() {
			var e desktopEvent
			if json.Unmarshal(scanner.Bytes(), &e) != nil {
				t.Fatal("invalid event")
			}
			if e["event"] == want {
				return e
			}
			if e["event"] != "status" {
				t.Fatal("unexpected event", e["event"], e["reason"])
			}
		}
		t.Fatal("missing event", want)
		return nil
	}
	send := func(c desktopCommand) {
		if err := json.NewEncoder(commands).Encode(c); err != nil {
			t.Fatal(err)
		}
	}
	read("ready")
	send(desktopCommand{Op: "configure"})
	send(desktopCommand{Op: "pair", Name: "Mac"})
	qr := read("qr")["code"].(string)
	raw, _ := encoding.DecodeString(strings.TrimPrefix(qr, "bivak://pair/v2#"))
	var channel pairing
	if json.Unmarshal(raw, &channel) != nil || channel.Version != 2 || channel.URL != desktopRelay {
		t.Fatal("bad invite")
	}
	wire, err := newProtocol(channel)
	if err != nil {
		t.Fatal(err)
	}
	temporary := <-connections
	if temporary.auth != wire.auth {
		t.Fatal("wrong temporary channel")
	}
	request, _ := json.Marshal(map[string]string{"op": "claim", "label": "Phone", "public": phonePoint})
	payload := wire.cipher.Seal(nil, nil, request, []byte("bivak:1:q:"+testNonce))
	if err := temporary.peer.Write(ctx, websocket.MessageText, []byte(testNonce+"."+encoding.EncodeToString(payload))); err != nil {
		t.Fatal(err)
	}
	claim := read("claim")
	d := phone{"first", claim["key"].(string), "Mac", true}
	send(desktopCommand{Op: "configure", Devices: []phone{d}})
	if len(connections) != 0 {
		t.Fatal("connected before approval")
	}
	send(desktopCommand{Op: "approve", Pin: claim["pin"].(string)})
	ack := make(chan bool, 1)
	go func() {
		_, data, err := temporary.peer.Read(ctx)
		if err != nil {
			ack <- false
			return
		}
		answer, _ := encoding.DecodeString(strings.TrimPrefix(string(data), testNonce+"."))
		clear, err := wire.cipher.Open(nil, nil, answer, []byte("bivak:1:a:"+testNonce))
		ack <- err == nil && strings.Contains(string(clear), `"approved":true`)
	}()
	read("paired")
	if !<-ack {
		t.Fatal("approval lost")
	}
	persistent := <-connections
	pair, _ := newProtocol(pairing{Key: d.Key})
	if persistent.auth == temporary.auth || persistent.auth != pair.auth {
		t.Fatal("wrong permanent channel")
	}
	send(desktopCommand{Op: "configure", Devices: []phone{d}})
	send(desktopCommand{Op: "configure"})
	if _, _, err := persistent.peer.Read(ctx); err == nil || ctx.Err() != nil {
		t.Fatal("revocation did not close the channel")
	}
	if len(connections) != 0 {
		t.Fatal("unchanged configuration redialed")
	}
}
