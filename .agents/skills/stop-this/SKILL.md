---
name: stop-this
description: End a local Android TV test session, close its live remote and shut down StashTV, including reused emulators. Use when asked to stop the app or end testing.
---

# Stop This

Run the [shutdown script](scripts/Stop-PippyRemote.ps1) directly from the repository root in PowerShell 7.4+. Never launch the app to discover a session.

```powershell
./.agents/skills/stop-this/scripts/Stop-PippyRemote.ps1
```

The script verifies StashTV and uses the [Start This](../start-this/SKILL.md) record in `artifacts/android-tv/` to skip screen and process discovery. It inspects live controls for unrecorded sessions and skips opening controls when the service is stopped.

- If several serials are listed, ask which to close and pass `-Serial emulator-N`.
- Use `-KeepEmulator` only when requested. Use `-InspectScreen` if the TV layout changed during testing.

When the script prints remote JSON, use it as `match` in cua_repl. Close only the matching in-app tab. Keep tokens out of reports.

```javascript
const tabs = () => cua.listTabs({browser:"iab", emit:false})
for (const tab of await tabs()) {
  if (!tab.url?.startsWith(match.origin + "/")) continue
  const u = new URL(tab.url)
  const bytes = new TextEncoder().encode(u.pathname + u.search)
  const digest = new Uint8Array(await crypto.subtle.digest("SHA-256", bytes))
  const hex = Array.from(digest, b => b.toString(16).padStart(2, "0")).join("")
  if (hex.toUpperCase() === match.hash) {
    await (await cua.getTab(tab.id, {browser:"iab"})).close()
    nodeRepl.write({closed: !(await tabs()).some(t => t.id === tab.id)})
    break
  }
}
```

Report the shutdown result and any remaining app process or forward printed by the script. Leave app data, the shared ADB server and unrelated tabs alone.
