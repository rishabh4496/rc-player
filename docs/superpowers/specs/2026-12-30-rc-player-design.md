# RC Player Prototype Design

**Status:** Approved by user (visual study & native architecture approved). Open prototype additions and verification target are tracked for final sign-off in `docs/superpowers/plans/2026-12-30-rc-player-prototype.md`.

## Intent

Build a native Android APK prototype for RC Player: a polished video player that plays local videos and videos from an SMB share on the local network. The player should include a playlist, responsive next/previous controls, preview behavior, and multiple visual themes. HDR should be available when the device and video support it. AI enhancement is represented by UI only in this prototype.

## Choices already approved

- Start from scratch in `F:\rc player`.
- Use native Android with Kotlin, Jetpack Compose, and Media3.
- Prioritize SMB for local-network playback.
- Implement real local and SMB playback, with HDR behavior limited to device-supported capabilities.
- Show AI enhancement controls as prototype UI; do not run an enhancement model in this version.
- Keep the approved skill set: `writing-plans`, `investigate-first`, `ui-ux-pro-max`, `design-system`, `test-driven-development`, `systematic-debugging`, `verification-before-completion`, `brainstorming`, and `plugin-management:plugin-management`. Use `subagent-driven-development` only after the implementation scope is approved.
- After scope approval, use 6 Codex agents, 2 Antigravity agents, and 1 Claude Haiku 5.5 agent.

## Approaches considered

1. **Native Kotlin + Compose + Media3 — selected.** Compose is Android's modern native UI toolkit. Media3 provides playback playlists and allows a custom `DataSource`, which can bridge SMB reads to the player. This puts Android playback, device capability checks, and the custom UI in one native app.
2. **Flutter UI with a native Media3 layer.** This could make a future cross-platform UI easier to share, but playback, HDR, and SMB would still need Android-specific integration across a plugin boundary.
3. **Custom decoder and renderer.** This gives the most low-level control, but requires substantially more playback and device-compatibility work before the prototype has a reliable player.

## First prototype behavior

- **Library:** Open local files through Android's file picker and browse video files on a configured SMB share.
- **Player:** Play/pause, seek, elapsed/remaining time, previous/next, playback speed, display fit/fill, and available audio/subtitle track selection.
- **Playlist:** Show the current queue and allow selecting the next item. SMB playback must tolerate disconnects and report actionable errors. “Instant next” is a performance goal to measure on a real SMB share, not a universal guarantee.
- **Preview:** Library & queue thumbnails PLUS on-demand timeline scrub-bar frame previews (approved by user).
- **Navigation & Copy Discipline:** Pure video-player UI across **Home**, **Library**, **Recent**, and **Settings** — no greetings ("Good morning"/"Good evening"), taglines, or unnecessary filler copy. Every screen shows direct media actions and status only.
- **Portrait & Fullscreen Landscape:** Full support for both portrait and immersive edge-to-edge fullscreen landscape playback (system bars hidden, auto-hiding HUD overlay, manual orientation toggle + lock, scrub preview popup, and side playlist queue drawer), plus responsive portrait/landscape layouts across Home, Library, Recent, and Settings.
- **Themes & Options:** 5 selectable dark themes (**Pulse**, **Aurora**, **Ember**, **True OLED**, **Glacier**) plus Settings options for orientation preference (`Auto` / `Portrait` / `Landscape`), default HDR mode, SMB prefetch toggle, scrub preview toggle, and saved SMB profiles.
- **HDR:** Query device/display capability and expose only modes the device can support. Android HDR playback requires both an HDR-capable decoder and display; supported formats and output can differ by device.
- **AI enhancement:** Include an AI panel/model selector as clearly labeled prototype UI. Do not imply processing is active or add model downloads in this prototype.

## Proposed addition awaiting approval

Bounded read-ahead and cache for the next SMB playlist item, plus cached thumbnails, could reduce wait time and make previews more responsive. This was proposed to support the requested fast next/preview experience; it is not yet approved as a feature.

## Constraints and non-goals

- This is an Android-only prototype. Cross-platform support is not part of the first slice.
- HDR, codec availability, and playback smoothness depend on the Android device, OS, file format, and network share.
- Real AI enhancement, universal format support, and guaranteed zero-delay SMB transitions are outside the approved first-prototype scope.
- Exact minimum Android version and performance target are not set until the target device is known.

## Open decisions for review

- Whether to include the proposed SMB read-ahead/cache.
- Whether preview means library/queue thumbnails, timeline scrub thumbnails, or both.
- Which Android device or emulator should be the initial verification target.
- Which visual direction should define the first theme; other themes can share the same component and spacing rules.

## Technical references

- [Android Compose-first guidance](https://developer.android.com/develop/ui/compose/first)
- [Media3 playback app guide](https://developer.android.com/media/implement/playback-app)
- [Media3 custom components and data sources](https://developer.android.com/media/media3/exoplayer/customization)
- [Android HDR playback requirements](https://developer.android.com/media/grow/hdr-playback)
