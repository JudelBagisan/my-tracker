# Device checks

Device: Redmi 10C · Android 13 (confirmed by user).

Local builds 1 (`0.1.1-dev`) and 2 (`0.1.2-dev`) passed compilation, lint, and signature verification on December 6, 2026. APKs are in `dist/my-tracker-dev-1.apk` and `dist/my-tracker-dev-2.apk`, signed by the same certificate. Install build 1 first, then install build 2 without uninstalling. No phone was connected during the build, so installation and runtime behavior remain unverified.

| Check | Build/run | Result |
|---|---|---|
| First install and launch | Pending | Not tested |
| Relaunch | Pending | Not tested |
| Rotation and larger text | Pending | Not tested |
| Second build updates without uninstall | Pending | Not tested |
| Displayed version changes after update | Pending | Not tested |

## F02 theme and navigation

The source compiles and passes lint; none of these checks has been executed on a device.

| Check | Build/run | Result |
|---|---|---|
| All five destinations open and selection is visible | Pending | Not tested |
| Home shortcuts open Expenses and Calendar | Pending | Not tested |
| Settings opens from each tab; Back returns to that tab | Pending | Not tested |
| System Back returns a non-Home tab to Home, then exits normally | Pending | Not tested |
| Rotation restores selected tab/settings and each screen's scroll position | Pending | Not tested |
| Font scale 1.3x or greater uses the section picker with all destinations reachable | Pending | Not tested |
| Largest phone text size and landscape remain scrollable | Pending | Not tested |
| TalkBack announces tab names, selected state, settings, and back controls | Pending | Not tested |
| Light app surfaces and system-bar icons remain readable with system dark mode on | Pending | Not tested |
| Placeholder screens make no false claims of saved data or working entry forms | Pending | Not tested |
