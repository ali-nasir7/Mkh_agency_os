# Local SMTP sink for the live test run: stores each message as a .eml file. Test-only, never deployed.
import asyncio, pathlib, time, sys
from aiosmtpd.controller import Controller
OUT = pathlib.Path(sys.argv[1])
class H:
    async def handle_DATA(self, server, session, envelope):
        name = OUT / f"{time.time_ns()}.eml"
        name.write_bytes(b"X-Rcpt: " + ",".join(envelope.rcpt_tos).encode() + b"\r\n" + envelope.content)
        return '250 OK'
c = Controller(H(), hostname='127.0.0.1', port=1025); c.start()
asyncio.get_event_loop().run_forever()
