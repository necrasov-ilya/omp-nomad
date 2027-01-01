package main

import (
	"context"
	"errors"
	"fmt"
	"os"
	"os/signal"
	"strings"
	"time"
)

// For headless hosts only. Show a short-lived invitation, never a permanent
// secret. A writable terminal is already checked by start.
func terminalInvite(file, name string) error {
	if _, err := os.Lstat(file); !errors.Is(err, os.ErrNotExist) {
		return errors.New("Already paired or unavailable. Use reset before pairing again.")
	}
	name = strings.TrimSpace(name)
	if name == "" || len([]rune(name)) > 48 || strings.IndexFunc(name, invalidLabel) >= 0 {
		return errors.New("Choose a short computer name.")
	}
	ctx, cancel := signal.NotifyContext(context.Background(), os.Interrupt)
	defer cancel()
	events := make(chan desktopEvent)
	invite := newEnrollment(name, func(event desktopEvent) {
		select {
		case events <- event:
		case <-ctx.Done():
		}
	}, cancel)
	if invite == nil {
		return errors.New("Could not start pairing.")
	}
	if len(invite.qr()["code"].(string)) > maxQRBytes {
		return errors.New("Choose a shorter computer name.")
	}
	go invite.run(ctx)
	var saved pairing
	finished := false
	defer func() {
		if !finished && saved.Key != "" && saved.matches(file) {
			os.Remove(file)
		}
	}()
	for {
		select {
		case <-ctx.Done():
			return errors.New("Pairing cancelled.")
		case event := <-events:
			switch event["event"] {
			case "qr":
				code := event["code"].(string)
				fmt.Println("Scan this private QR in Bivak within two minutes.")
				fmt.Print(renderQR(code))
				fmt.Println("Or paste this one-time code in Bivak:", code)
			case "claim":
				fmt.Printf("Confirm %s. Type the six digits displayed on your phone: ", event["label"])
				input := make(chan string, 1)
				go func() { var value string; fmt.Scanln(&value); input <- value }()
				select {
				case <-ctx.Done():
					return errors.New("Pairing cancelled.")
				case <-time.After(time.Until(invite.expires)):
					return errors.New("Invitation expired.")
				case pin := <-input:
					if pin != event["pin"] || time.Now().After(invite.expires) {
						return errors.New("Pairing cancelled.")
					}
					var err error
					saved, err = savePair(file, pairing{2, desktopRelay, event["key"].(string), name})
					if err != nil {
						return err
					}
					invite.approval <- pin
				}
			case "paired":
				finished = true
				fmt.Println("Paired. Start the bridge with: bivak-bridge run")
				return nil
			case "error":
				return errors.New("Pairing failed. Check the network and create a fresh invitation.")
			}
		}
	}
}
