package main

import (
	"context"
	"encoding/json"
	"fmt"
	"reflect"
	"strings"
	"testing"
)

const hosts = `{"version":1,"hosts":[
 {"instanceId":"7bc41aa9","generation":2,"sessionId":"s2","sessionName":"Привет","cwd":"/private/dev/repo","relayConnected":true,"model":{"provider":"p","id":"m"},"busy":true,"access":"control"},
 {"instanceId":"2bc51ab1","generation":3,"sessionId":"s3","sessionName":null,"cwd":"C:\\Private\\Other","relayConnected":true,"model":null,"busy":null,"access":"view"},
 {"instanceId":"8bc41aa9","generation":4,"sessionId":"s4","sessionName":"offline","relayConnected":false,"access":"control"}
]}`

func TestList(t *testing.T) {
	r := registry{name: "Computer", invoke: func(_ context.Context, args ...string) ([]byte, error) {
		if !reflect.DeepEqual(args, []string{"collab", "list", "--json"}) {
			t.Fatal(args)
		}
		return []byte(hosts), nil
	}}
	got, _ := json.Marshal(r.respond(t.Context(), []byte(`{"op":"list"}`)))
	const want = `{"name":"Computer","sessions":[{"id":"7bc41aa9","generation":2,"sessionId":"s2","title":"Привет","project":"repo","model":"p/m","busy":true,"access":"view"},{"id":"2bc51ab1","generation":3,"sessionId":"s3","title":"","project":"Other","model":"","busy":null,"access":"view"}]}`
	if string(got) != want {
		t.Fatalf("bad list: %s", got)
	}
}

func TestLink(t *testing.T) {
	const id = "7bc41aa9"
	view := request{"link", id, 2, "s2", "view"}
	control := request{"link", id, 2, "s2", "control"}
	const fakeURL = "https://my.omp.sh/#0000000000000000."
	short, long := fakeURL+strings.Repeat("A", 43), fakeURL+strings.Repeat("B", 64)
	for _, tc := range []struct {
		name         string
		allow        bool
		q            request
		generation   int
		link, access string
		expected     any
	}{
		{"read", false, view, 2, short, "view", replyLink{short}},
		{"write", true, control, 2, long, "control", replyLink{long}},
		{"downgrade", true, view, 2, short, "view", replyLink{short}},
		{"writeDisabled", false, control, 0, "", "", replyError{"denied"}},
		{"readOnlyRoom", true, request{"link", "2bc51ab1", 3, "s3", "control"}, 0, "", "", replyError{"denied"}},
		{"wrongSession", true, request{"link", id, 2, "s3", "control"}, 0, "", "", replyError{"stale"}},
		{"wrongGeneration", false, request{"link", id, 1, "s2", "view"}, 0, "", "", replyError{"stale"}},
		{"injection", true, request{"link", "--help", 2, "s2", "view"}, 0, "", "", replyError{"stale"}},
		{"changedDuringRequest", true, control, 3, long, "control", replyError{"stale"}},
		{"wrongAccess", false, view, 2, long, "control", replyError{"denied"}},
		{"untrustedToken", false, view, 2, long, "view", replyError{"denied"}},
		{"unknownAction", false, request{Op: "start"}, 0, "", "", replyError{"denied"}},
	} {
		t.Run(tc.name, func(t *testing.T) {
			listed := false
			r := registry{control: tc.allow, invoke: func(_ context.Context, args ...string) ([]byte, error) {
				if strings.Join(args, " ") == "collab list --json" {
					listed = true
					return []byte(hosts), nil
				}
				want := "collab link " + id
				if tc.q.Access == "view" {
					want += " --view"
				}
				if !listed || tc.generation == 0 || strings.Join(args, " ") != want+" --json" {
					t.Fatal(args)
				}
				return []byte(fmt.Sprintf(`{"version":1,"instanceId":"%s","generation":%d,"access":"%s","url":"%s"}`, id, tc.generation, tc.access, tc.link)), nil
			}}
			b, _ := json.Marshal(tc.q)
			if result := r.respond(t.Context(), b); result != tc.expected {
				t.Fatalf("bad response type or value: %T", result)
			}
		})
	}
}
