#!/usr/bin/env python3
"""SMS-DELIVER PDU (hex) for "adb emu sms pdu": sender, text (UCS2), and a sending time HOURS in the past.
Used to test texts that a bulk line delivers long after sending them."""
import sys, datetime

def semi(n):
    s = "%02d" % n
    return s[1] + s[0]

sender, text, hours = sys.argv[1], sys.argv[2], float(sys.argv[3])
digits = sender.lstrip("+")
oa = digits + ("F" if len(digits) % 2 else "")
oa = "".join(oa[i + 1] + oa[i] for i in range(0, len(oa), 2))
t = datetime.datetime.now(datetime.timezone.utc) - datetime.timedelta(hours=hours)
scts = "".join(semi(x) for x in (t.year % 100, t.month, t.day, t.hour, t.minute, t.second)) + "00"
ud = text.encode("utf-16-be")
pdu = "00" + "04" + "%02X" % len(digits) + ("91" if sender.startswith("+") else "81") + oa + "00" + "08" + scts + "%02X" % len(ud) + ud.hex().upper()
print(pdu)
