"""Run in a dedicated test pane. Echo synthetic input summaries, never type secrets."""
import hashlib
import os
import select
import termios
import tty

old = termios.tcgetattr(0)
try:
    tty.setraw(0)
    # Enable before the client attaches so reconnect mode recovery is exercised.
    os.write(1, b'\x1b[?2004hTERMINAL-PROBE (synthetic input only, Ctrl-] exits)\r\n')
    while select.select([0], [], [], 120)[0]:
        data = bytearray(os.read(0, 65536))
        if not data or data == b'\x1d':
            break
        while select.select([0], [], [], 0.6 if len(data) >= 512 else 0.075)[0]:
            chunk = os.read(0, 65536)
            if not chunk:
                break
            data.extend(chunk)
        if data == b'\x1e':
            os.write(1, b'\x1b[>4;2mEXTENDED\r\n')
            continue
        if data == b'\x1f':
            os.write(1, b'\x1b[>4;0mLEGACY\r\n')
            continue
        summary = f'{len(data)} {hashlib.sha256(data).hexdigest()}'
        if len(data) <= 32:
            summary += ' ' + data.hex()
        os.write(1, ('RX ' + summary + '\r\n').encode())
finally:
    os.write(1, b'\x1b[>4;0m\x1b[?2004l')
    termios.tcsetattr(0, termios.TCSANOW, old)
