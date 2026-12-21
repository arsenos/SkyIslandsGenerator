# Opening your Hytale server to the internet

This guide lets people outside your home join the server running on your PC
(`C:\HytaleServerTest`). You do it once; it takes about 15 minutes.

**What to open:** port **5520**, protocol **UDP** only.
The official Hytale Server Manual says Hytale uses "the QUIC protocol over UDP
(not TCP)" and that "TCP forwarding is not required". If a router asks for a
protocol, pick UDP. Picking TCP alone will not work.

To use another port, start the server with `--bind <port>` (the default is
`0.0.0.0:5520`), for example `.\start-server.ps1 -ExtraArgs "--bind 5521"`, then
use that number everywhere below instead of 5520.

## 1. Give the PC a fixed local address

Your router hands out local addresses (like `192.168.2.37`) and can change them.
The port forward points at one address, so it must stay the same.

1. Press the Windows key, type `cmd`, press Enter.
2. Type `ipconfig` and press Enter.
3. Under your active adapter (Ethernet, or "Wireless LAN adapter Wi-Fi"), note:
   - **IPv4 Address**: your PC's local address, e.g. `192.168.2.37`
   - **Default Gateway**: your router's address, e.g. `192.168.2.1`
4. In the router (see step 2 for how to get in), find the list of connected
   devices and turn on **reserved IP / DHCP reservation** for your PC.
   On Bell hubs this is a "Reserved IP" switch on the device; on other routers
   look for "Address Reservation" or "DHCP Reservation".
   Reserving in the router is better than setting a static IP in Windows,
   because it cannot clash with another device.

Tip: a wired (Ethernet) connection is more stable than Wi-Fi for a server.

## 2. Forward UDP 5520 in your router

Every rule needs the same four things: name `Hytale`, protocol **UDP**,
external and internal port **5520**, and your PC (or its IPv4 from step 1).

**Bell Home Hub 3000 / 4000, Giga Hub** (Bell Fibe)
1. In a browser go to `192.168.2.1` (or bell.ca/mymodem).
2. Admin password: on the Home Hub 4000 / Giga Hub, use the arrows on the
   modem's front screen to pick "Modem Management" and press OK; on the
   Home Hub 3000 it is the serial number on the back sticker.
3. Open **Advanced tools and settings**, then **Port forwarding**.
4. Create a new rule with the values above, make it active, save.
   Exact button names vary by firmware ("Virtual Servers" on older 3000s).
   Note: Bell Wireless Home Internet (not Fibe) uses carrier-grade NAT, so port
   forwarding cannot work there (see step 4).

**Vidéotron Helix (Helix Fi app)**
Vidéotron's Helix Fi app lists "change port forwards" as a feature. Vidéotron
does not publish the exact menu path, so it may differ, but Helix runs on the
same platform as Rogers Xfinity, where the path is:
1. Open the Helix Fi app and sign in with your Vidéotron account.
2. Tap **Wi-Fi** > your Wi-Fi equipment > **Advanced settings** >
   **Port forwarding**.
3. **Add port forward**, pick your PC from the device list (it must be online),
   choose **Manual setup**, enter UDP 5520, save.
If you can't find it, call Vidéotron support and ask them to "forward UDP port
5520 to my PC".

**Your own router (TP-Link, Asus, Netgear, etc.)**
1. Open the Default Gateway address from step 1 in a browser. Common ones are
   `192.168.0.1` and `192.168.1.1`. The login is usually on a sticker.
2. Look for **Port Forwarding**, **Virtual Server** or **NAT** (often under
   Advanced). Add the rule above and save.
3. If you have your own router *behind* an ISP modem, the ISP modem must also
   pass traffic through (bridge/advanced DMZ to your router), or you would need
   to forward twice. Search your two models together if unsure.

## 3. Allow the port in Windows Defender Firewall

Right-click Start > **Terminal (Admin)** or **Windows PowerShell (Admin)**, then run:

```powershell
New-NetFirewallRule -DisplayName "Hytale Server" -Direction Inbound -Protocol UDP -LocalPort 5520 -Action Allow
```

This is the exact rule from the Hytale Server Manual. To check it later:
`Get-NetFirewallRule -DisplayName "Hytale Server"`.
To remove it: `Remove-NetFirewallRule -DisplayName "Hytale Server"`.

If Windows pops up a "Allow Java through the firewall" window when the server
starts, allow **Private** only; the rule above already covers internet players.

## 4. Find the address players use

1. On the PC, search the web for "what is my ip". That number is your
   **public IP** (different from the local `192.168...` one).
2. Players connect to `your.public.ip:5520`, e.g. `203.0.113.25:5520`.
3. You, on the same PC or home network, should keep using `127.0.0.1` or the
   local IPv4; joining your own public IP from inside may not work on some routers.

**Your public IP can change** (after a modem restart or outage). A free dynamic
DNS name fixes that: sign up at duckdns.org (or No-IP), pick a name like
`skyislands.duckdns.org`, and install their small Windows updater so the name
always points at your current IP. Players then use
`skyislands.duckdns.org:5520`.

**Check for CGNAT** (shared address, port forwarding impossible): in the
router's status page, find the **WAN / Internet IP**. If it differs from the
"what is my ip" result (often it starts with `100.64` to `100.127` or `10.`),
you are behind carrier-grade NAT. Call your ISP and ask for a public IPv4
address. If they can't, use a rented server host instead. (If it starts with
`192.168.`, you have a second router in front: see the last point of step 2.)

## 5. Test from outside

- Testing from your own PC or Wi-Fi does not prove anything. Test from outside.
- Easiest: ask a friend to join with `your.public.ip:5520`.
- Or: turn Wi-Fi off on a laptop and tether to your phone on mobile data, then
  join from that laptop.
- Most "open port checker" websites only test TCP. Hytale is UDP, so those sites
  will say "closed" even when everything works. Ignore them; a real join is the test.
- If it fails: is the server running? Is the rule UDP (not TCP)? Does the rule
  point at the PC's current IPv4? Is the firewall rule there? CGNAT?

## 6. Security, in short

- You are opening only **one UDP port** to one program. Never forward anything
  else (especially Remote Desktop 3389, file sharing, or "DMZ" for the whole PC).
- Keep Windows, Java and the Hytale server updated.
- If you can, run the server under a normal (non-administrator) Windows account.
- Players can see your home IP. That allows denial-of-service attacks against
  your internet connection. A rented host, or a proxy in front of the server,
  hides it. Keep this in mind before going fully public.
- Keep a copy of your backups off this PC (USB drive or cloud), so a crash,
  disk failure or attack does not take the world with it.
- Hytale's manual notes that some unusual NAT setups ("symmetric NAT") can cause
  trouble; a rented host is the fix there too.

**To close everything again:** delete the `Hytale` rule in your router
(and the IP reservation if you like), then run
`Remove-NetFirewallRule -DisplayName "Hytale Server"` in an admin PowerShell.

## Sources

- Hytale Server Manual (Hypixel Studios): https://support.hytale.com/hc/en-us/articles/45326769420827
- Bell, modem interface for Home Hub 3000/4000 and Giga Hub: https://support.bell.ca/internet/connection-help/how_to_use_modem_GUI?step=3
- Bell Community, Home Hub 4000 port forwarding (staff reply): https://forum.bell.ca/t5/internet/home-hub-4000-modem-not-allowing-open-ports/td-p/1239
- Bell port forwarding and CGNAT notes (third party): https://natchecker.com/blog/bell-port-forwarding
- Helix Fi app listing: https://apps.apple.com/ca/app/helix-fi/id1440633316?l=en
- Helix Fi installation guide: https://www.manualslib.com/manual/1808667/Helix-Fi.html
- Rogers Xfinity port forwarding (same platform as Helix): https://www.rogers.com/support/internet/use-port-forwarding-with-rogers-xfinity
- TP-Link address reservation: https://www.tp-link.com/ca/support/faq/489
- Finding your IPv4 with ipconfig: https://www.laptopmag.com/how-to/how-to-find-your-ipv4-address-for-port-forwarding-on-windows-10
- DuckDNS install options: https://www.duckdns.org/install.jsp
