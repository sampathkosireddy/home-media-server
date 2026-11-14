"""Network interfaces, the laptop's LAN address, and the Windows network profile."""

from __future__ import annotations

import ipaddress
import json
import logging
import os
import socket
import subprocess
import sys
from dataclasses import dataclass

import psutil

log = logging.getLogger(__name__)


@dataclass(frozen=True)
class Interface:
    name: str
    ip: str
    netmask: str | None


def lan_interfaces() -> list[Interface]:
    """IPv4 interfaces that are up, excluding loopback and link-local (169.254.x)."""
    stats = psutil.net_if_stats()
    result = []
    for name, addrs in psutil.net_if_addrs().items():
        if name in stats and not stats[name].isup:
            continue
        for addr in addrs:
            if addr.family != socket.AF_INET:
                continue
            ip = ipaddress.ip_address(addr.address)
            if ip.is_loopback or ip.is_link_local:
                continue
            result.append(Interface(name, addr.address, addr.netmask))
    return result


def local_ip_for(remote_ip: str) -> str | None:
    """The local address Windows would use to reach `remote_ip` (no packet is sent)."""
    with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as s:
        try:
            s.connect((remote_ip, 1900))
            return s.getsockname()[0]
        except OSError:
            return None


def primary_ipv4() -> str | None:
    """The address on the interface that has the default route (usually Wi-Fi)."""
    ip = local_ip_for("8.8.8.8")
    if ip and not ip.startswith("127."):
        return ip
    interfaces = lan_interfaces()
    return interfaces[0].ip if interfaces else None


def interface_name_for(ip: str) -> str | None:
    for iface in lan_interfaces():
        if iface.ip == ip:
            return iface.name
    return None


# One PowerShell call (startup is the slow part) for the network profiles and the
# inbound firewall rules Windows has for our own program ($env:HMS_PROGRAM).
_WINDOWS_STATE_SCRIPT = r"""
$profiles = @(Get-NetConnectionProfile | ForEach-Object {
    [pscustomobject]@{ Name = $_.Name; InterfaceAlias = $_.InterfaceAlias; Category = $_.NetworkCategory.ToString() } })
$rules = @()
if ($env:HMS_PROGRAM) {
    $rules = @(Get-NetFirewallApplicationFilter -Program $env:HMS_PROGRAM -PolicyStore ActiveStore -ErrorAction SilentlyContinue |
        Get-NetFirewallRule -PolicyStore ActiveStore |
        Where-Object { $_.Direction.ToString() -eq 'Inbound' -and $_.Enabled.ToString() -eq 'True' } |
        ForEach-Object { [pscustomobject]@{ Action = $_.Action.ToString(); Profile = $_.Profile.ToString() } })
}
[pscustomobject]@{ Profiles = $profiles; Firewall = $rules } | ConvertTo-Json -Compress -Depth 4
"""

_FIREWALL_PROFILE = {"Public": "Public", "Private": "Private", "DomainAuthenticated": "Domain"}


def own_program() -> str | None:
    """The executable that actually owns our sockets (what firewall rules refer to)."""
    try:
        return psutil.Process().exe()
    except psutil.Error:
        return None


def windows_state(program: str | None) -> dict:
    """{"Profiles": [{Name, InterfaceAlias, Category}], "Firewall": [{Action, Profile}]}."""
    empty = {"Profiles": [], "Firewall": []}
    if sys.platform != "win32":
        return empty
    env = dict(os.environ, HMS_PROGRAM=program or "")
    try:
        out = subprocess.run(
            ["powershell.exe", "-NoProfile", "-NonInteractive", "-Command", _WINDOWS_STATE_SCRIPT],
            capture_output=True, text=True, timeout=20, env=env,
            creationflags=getattr(subprocess, "CREATE_NO_WINDOW", 0),
        ).stdout.strip()
        data = json.loads(out) if out else {}
    except (OSError, ValueError, subprocess.SubprocessError) as exc:
        log.warning("Couldn't read network profiles or firewall rules: %s", exc)
        return empty
    return {key: [x for x in (data.get(key) or []) if isinstance(x, dict)] for key in empty}


def firewall_blocks(rules: list[dict], category: str | None) -> bool:
    """True if an enabled inbound Block rule covers the current network type.
    Block rules win over Allow rules in Windows Firewall."""
    wanted = _FIREWALL_PROFILE.get(category or "")
    for rule in rules:
        if rule.get("Action") != "Block":
            continue
        profiles = {p.strip() for p in str(rule.get("Profile", "")).split(",")}
        if "Any" in profiles or (wanted and wanted in profiles):
            return True
    return False


def network_status() -> dict:
    """What the UI needs: our LAN IP, whether its network is Public, and whether
    Windows Firewall blocks this app on it."""
    ip = primary_ipv4()
    iface = interface_name_for(ip) if ip else None
    state = windows_state(own_program())
    profile = next((p for p in state["Profiles"] if p.get("InterfaceAlias") == iface), None)
    category = profile.get("Category") if profile else None
    return {
        "ip": ip,
        "interface": iface,
        "network": profile.get("Name") if profile else None,
        "category": category,
        "public": category == "Public",
        "firewall_blocked": firewall_blocks(state["Firewall"], category),
    }
