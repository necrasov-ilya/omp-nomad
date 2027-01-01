//go:build !windows

package main

// Only readable by the owner (file 0600, directory 0700).
func protect(data []byte) ([]byte, error)   { return data, nil }
func unprotect(data []byte) ([]byte, error) { return data, nil }
