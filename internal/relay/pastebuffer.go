package relay

import (
	"crypto/rand"
	"encoding/hex"
)

// PasteBufferName is a tmux buffer name for a single paste. Buffers are
// shared by the whole tmux server, so with a fixed name two clients pasting
// at once could get each other's text.
func PasteBufferName() string {
	b := make([]byte, 6)
	rand.Read(b)
	return "ssh-to-go-paste-" + hex.EncodeToString(b)
}
