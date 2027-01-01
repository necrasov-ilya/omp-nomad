package main

import (
	"context"
	"crypto/ecdh"
	"encoding/json"
	"strings"
	"testing"
	"time"
)

// Public interop fixture shared with Android BridgeInviteTest. Private test
// scalars 1 and 2, never used for enrollment outside this unit test.
const phonePoint = "BHzyexiNA09-ilI4AwS1GsPAiWnid_IbNaYLSPxHZpl4B3dVENuO0EApPZrGn3Qw27p9reY86YIpngS3nSJ4c9E"

func TestEnrollmentProof(t *testing.T) {
	ctx, cancel := context.WithTimeout(t.Context(), 2*time.Second)
	defer cancel()
	var sent []desktopEvent
	enroll := newEnrollment("Mac", func(e desktopEvent) { sent = append(sent, e) }, cancel)
	raw := make([]byte, 32)
	raw[31] = 1
	enroll.ephemeral, _ = ecdh.P256().NewPrivateKey(raw)
	enroll.channel.Key = testKey
	qr := enroll.qr()["code"].(string)
	b, err := encoding.DecodeString(strings.TrimPrefix(qr, "bivak://pair/v2#"))
	if err != nil || !strings.Contains(string(b), "BGsX0fLhLEJH-Lzm5WOkQPJ3A32BLeszoPShOUXYmMKWT-NC4v4af5uO5-tKfA-eFivOM1drMV7Oy7ZAaDe_UfU") {
		t.Fatal("invalid invite")
	}
	enroll.approval <- "338308"
	body, _ := json.Marshal(map[string]string{"op": "claim", "label": "Android", "public": phonePoint})
	reply := enroll.respond(ctx, body)
	if len(sent) != 1 || sent[0]["event"] != "claim" || sent[0]["pin"] != "338308" || sent[0]["key"] != "CFRNB7t8BPiVHam7LPVTDEy8lrGVpxgTANspTgGf4DI" {
		t.Fatal("interop mismatch")
	}
	if strings.Contains(string(b), sent[0]["key"].(string)) {
		t.Fatal("permanent key leaked in QR")
	}
	m, ok := reply.(map[string]any)
	if !ok || m["proof"] != "ZG8v7dP8KpAY4HYHrvhJnAOF1D4B9OEyUIijYqoQ6Zw" || m["approved"] != true {
		t.Fatal("approval mismatch")
	}
	if enroll.respond(ctx, body) != (replyError{"expired"}) {
		t.Fatal("reused invitation")
	}
	if !enroll.sent() || ctx.Err() == nil || sent[1]["event"] != "paired" {
		t.Fatal("rendezvous did not close")
	}
}

func TestEnrollmentRequiresConsent(t *testing.T) {
	for _, test := range []string{"expired", "denied", "invalid"} {
		ctx, cancel := context.WithTimeout(t.Context(), time.Second)
		invite := newEnrollment("Mac", func(e desktopEvent) {}, cancel)
		public := phonePoint
		if test == "expired" {
			invite.expires = time.Now().Add(-time.Second)
		}
		if test == "invalid" {
			public = "bad"
		}
		body, _ := json.Marshal(map[string]string{"op": "claim", "label": "Phone", "public": public})
		invite.approval <- "wrong"
		result := invite.respond(ctx, body)
		cancel()
		if result != (replyError{test}) || invite.accepted {
			t.Fatal("invalid consent accepted", test)
		}
	}
}
