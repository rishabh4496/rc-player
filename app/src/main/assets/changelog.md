# RC Player version history
<!--
The app shows this file on its Updates screen, and each GitHub release uses its version's
section as the release notes. Format: "## <version> (<yyyy-mm-dd>)", then "### <heading>"
groups of "- " points. Newest first.
-->

## 0.8.0 (2027-01-03)

### New
- Built-in FFmpeg 9.0.1 multi-decoder and demuxer for difficult and legacy formats including TS, M2TS, MTS, MKV, MP4, AVI, WMV, ASF, FLV, VOB, RM/RMVB, OGV and raw streams (25 video decoders and 20 audio decoders, automatic fallback and broadcast deinterlacing).
- Decoders & Engine Logging manager in the Lab tab: inspect built-in FFmpeg and hardware codec inventories, toggle FFmpeg video/audio/demuxer engines individually, and view a live diagnostic console.
- Velocity-sensitive touch scrubbing and progressive accelerating hold-to-seek for on-screen buttons, keyboard and handheld controllers, plus a 25%–300% Seek Sensitivity slider in Settings.
- Flat 8-tool horizontal full-screen toolbar (`Speed · Audio · Subs · Resize · Compare · Picture · AI · Playlist`) with the redundant More popup removed and Keyboard Shortcuts moved into Settings.
- Folder-scoped Playlist inside the player (lists only videos from the current folder) and wider, comfortably spaced landscape transport controls.

### Fixed
- Native FFmpeg stability and safety: zeroed audio decoder input padding, reset resampler state across seeks/flushes, eliminated a lock-ordering deadlock and interrupted-release race in the software video decoder, cleaned up worker threads on decoder init failure, and rejected malformed zero-length NAL packets.
- Preloaded next-item decoder fallback errors no longer cut off and skip the currently playing video.
- Eliminated per-frame GL texture wrapper allocations on the AI/enhancement render thread and accurately labeled shader CPU submission timing.
- Touch scrubbing now starts from the live playback position after a finger dwell, `Ctrl + ←/→` no longer auto-repeats at 5 minutes per second, Quad-view dividers expose separate horizontal and vertical accessibility sliders, the Engine Log console stays scrolled when full, and removed a stray prefix on sleep timer text.
- Hardened in-app updater: validates `Content-Range` on partial resumes, recovers cleanly from HTTP 416 or mismatched `.part` files, tightens loopback URL checks, discards corrupt or conflicting-signature APKs, expires stale install flags, and enforces HTTPS-only release feed redirects.
- Hardened networking and casting: strips credentials across cross-origin HTTP redirects, enforces same-host checks on UPnP/DLNA device descriptions, adds FTP `SIZE` lookup, DLNA directory pagination, single-pass XML entity decoding, immediate socket teardown on cancelled endpoint probes/prefetches, appends BouncyCastle at lowest JCA priority, stops a connecting TV when switching cast targets, parses namespaced TV transport state XML, and skips unsupported binary `.sup` subtitles when casting.
- Expanded `AndroidManifest.xml` intent filters with container MIME types and all supported video extensions, fixed `SessionOnlySecretVault` credential removal, switched AI model verification to streaming SHA-256, preserved numeric TV show titles like `2020` in TMDB parsing, and fixed SAF subtitle folder persistence.

## 0.7.1 (2027-01-02)

### Faster
- The app starts sooner. Security code that only SFTP needs is now loaded on your first SFTP connection instead of at every launch.

### Fixed
- With large system text, the portrait player no longer draws the timeline over the badges, and tool names are shown in full.
- On very narrow screens the player controls sit below the video, and "Up next" scrolls.
- The Liquid Glass tab bar keeps all four tabs on screen.
- Tab names and the Continue Watching card are no longer cut off.
- A playback error is no longer covered by the status badges.
- The search button opens the keyboard.
- Rotating the screen keeps open Settings pickers, dialogs and typed subtitle text.
- Settings opened from the player goes back to the tab you started on.
- The keyboard no longer covers text fields in Settings.
- The app no longer flashes the default theme while it opens.
- A dismissed casting error stays dismissed, and the audio and subtitle panels say which choices cannot change the TV.
- Subtitle search says when nothing was found and shows which subtitle is downloading.
- Date and length groups follow the sort direction.
- A folder that becomes empty closes by itself.
- Keyboard and controller speed keys reach 3x and 4x.
- A pinned shared folder stays pinned correctly after the share changes.
- Local sharing restarts when the Wi-Fi address changes.
- If an in-app update fails to start installing, a later install from elsewhere no longer opens the app by itself.

## 0.7.0 (2027-01-02)

### New
- In-app updates: the app tells you when a new version is out, downloads it, installs it and opens again.
- Updates screen with the notes for every version since 0.1.0.
- Every screen size MX Player offers is available on the full-screen toolbar: Fit, Stretch, Crop, 100%, 1:1, 4:3, 16:9, 18:9, 21:9 and 2.35:1. Your choice is remembered.
- Keyboard and handheld controller support: play and pause, seek, volume, mute, next and previous, speed, subtitles, audio track, repeat, queue and back. Press F1 or / for the list of keys.
- Hold forward or back, on screen or on a keyboard or controller, to run through the video 20 seconds at a time with the picture updating as you go. A tap still skips 10 seconds.
- While you seek (keys or controller, the 10-second buttons, swiping, double tapping or dragging the bar) only the timeline is on screen, so nothing covers the picture.

### Fixed
- Playback no longer stops with "Playback failed" after seeking while an AI enhancement or picture effect is on.
- Switching from Stretch to Crop no longer leaves the picture at the wrong height.
- The app no longer checks every installed AI model on the main thread while starting.
- Playback no longer rewrites the whole watch history and re-sorts the library every three seconds.
- Fixed a graphics memory leak when an AI enhancement shader fails to start.
- The Library "Network" button counts and opens the hosts saved in Network, not only old SMB shares.
- Editing a network host no longer starts the next video with data fetched from the old server.
- Seek previews no longer wait behind folder thumbnails.
- Continue Watching shows a preview for network videos.
- A flat equaliser stays switched off.
- A speed chosen while holding for 2x is no longer undone when you let go.
- Importing a video right after opening the app no longer loses its last-played time.
- Episodes of one show no longer ask TMDB the same question again and again.
- Subtitle downloads work with plain HTTP links from OpenSubtitles, and a blank language no longer builds a broken search.
- Replies from a TV during casting are size-limited and cannot redirect the app elsewhere.
- The AI badge no longer turns on for a frame that was not enhanced.
- Background errors are written to the log instead of being discarded.
- Jellyfin listings ask for file sizes and media details correctly again.
- A pinned Plex folder opens with working breadcrumbs, cache and pin state.
- A saved host you delete or edit is no longer brought back or overwritten by network discovery.
- WebDAV and web folders list files when the server spells its own name in different capitals.
- Links with square brackets or a bare percent sign open.
- The built-in share page lists its videos if the direct list cannot be read.
- Seeking in an FTP video no longer waits for the server to answer for the abandoned download.
- One slow TV no longer stops other TVs from being found, and a VPN no longer hides them.
- Quick seeks and play/pause taps while casting reach the TV in order.
- The picture-in-picture play button follows the TV while casting.
- A video removed from the library while still playing no longer returns to Continue Watching.
- Importing the same file again after granting media access no longer lists it twice.
- Choosing a subtitle file from cloud storage no longer freezes the screen.
- Double-tapping to seek or pause leaves the on-screen controls as they were.
- The seek bar ticks at chapter marks even when chapters load late.
- The Wi-Fi scan stops as soon as you pick a host.
- A saved host that needs signing in again asks for it from Favorites and the new-tab list too.
- Saving a host keeps an address that discovery updated while the editor was open.
- A typed host password is no longer kept in Android saved state.
- An SMB error with no open share can be dismissed.
- Refusing access to videos now shows "Allow access" instead of an empty library.
- A resume position is no longer moved backwards by a late save, or lost once you allow media access after picking a file.
- Resume on the Continue Watching card is followed by the next episode, not by older history.
- Adding a video to the queue twice no longer makes the queue jump back to the first copy.
- Audio delay no longer shifts the timeline, so skips and resume stay exact.
- Saving playback positions no longer decrypts your saved passwords each time.
- A large library is grouped in the background, and scanning it no longer holds up position saves.
- A preview that was cut off or failed is fetched again.
- Renaming a saved host updates its pinned folders.
- A file that cannot be imported now says so.
- Hiding one title's artwork no longer makes every poster blink.
- While casting, the timeline follows a held seek, and speed and A–B loop are shown as unavailable.
- Stopping a cast keeps the list of TVs.
- A DLNA folder that lists a video twice no longer closes the app.
- A host's other address is only saved once it has actually opened the folder.
- LAN discovery reads a computer's name and identity over Wi-Fi even with a VPN on, and asks each machine once.
- A prepared next network video starts from memory without waiting for the server.
- Jellyfin folders open with fewer requests.
- Dual-stack devices are no longer missed when they announce their IPv6 address first.
- Two sign-ins to one SMB server no longer throw away each other's connection.

### Known limits
- Keyboard and controller support was tested with simulated key presses, not with a physical controller.
- If a server's address changes, the app can still send an HTTP or WebDAV password to the device that now has the old address.

## 0.6.3 (2027-01-02)

### Fixed
- The player's side panels (Speed, AI, Picture, Audio, Subtitles) scroll with a finger drag again, and their sliders can be dragged.
- AI and picture enhancement stay on while a panel is open, so you see each change as you make it.
- Sleep timer "End of video" works with Repeat 1, stops at the end instead of starting the next video, and stays set when you skip.
- The open panel tab scrolls into view.
- The Quad comparison no longer shows an internal model name, labels are no longer hidden behind the panel, and the portrait divider is not limited by an open panel.
- The playlist opens at the current video in portrait and foldable layouts.
- A long "Cast to TV" list scrolls.
- The delay reset button reads "Reset".

### Known limits
- Keeping enhancement on behind a panel uses more GPU.
- NCNN AI models pause above 1x speed.
- HDR, network playback, casting and foldables were not tested on a device.

## 0.6.2 (2027-01-02)

### Improved
- GPU AI enhancement is faster. On a Xiaomi Pad 7, FSRCNNX High dropped from 29.5 ms to 13.7 ms per 720p frame and Anime4K UL from 40.8 ms to 26.0 ms.
- Sort order is kept separately for the library and for network folders.
- The local share server, TMDB requests and settings storage are hardened.

### Fixed
- Holding for 2x no longer collapses the frame rate, and GPU AI enhancement stays on at higher speeds.
- Comparison views no longer stay on after being turned off.
- Full screen, split window, foldable and picture-in-picture layout problems.
- The seek bar responds to a single tap on long files.
- Subtitle selection, delay, outline and size in picture-in-picture.
- The options menu opens on the correct side.

### Changed
- App data is no longer included in cloud backup or phone-to-phone transfer. Updating in place keeps it.

### Known limits
- Some heavy AI models are too slow to run live on the Xiaomi Pad 7 and are replaced during playback.

## 0.6.1 (2027-01-01)

### New
- Light tilt, entrance, reveal and play/pause motion, turned off on low-memory devices.

### Improved
- Logo, quick sources and library actions share one compact row, and every screen has a smaller header.
- Smoother library scrolling and exact seeking on the timeline.

### Fixed
- AI enhancement no longer stalls playback when the device cannot run the chosen model. A real-time shader takes over.
- NCNN model loading and processing errors.
- The resume position is saved while a video plays and kept when you press Back.

### Known limits
- Switching AI models lowers the frame rate for a few seconds.
- A video seeked while paused stays unenhanced for that frame.

## 0.6.0 (2027-01-01)

### New
- First stable release of the 0.6 series.
- Play and pause buttons in picture-in-picture, and layouts for foldable phones.
- Direct HLS playback and loading M3U playlists from Open Link.
- Verified FTPS, pinned SFTP host keys and a per-host choice to allow unencrypted connections.
- TMDB credit and thirteen Style Studio layouts.

### Improved
- Casting continues to the next queue item and finds subtitle files next to the video.
- Player controls, fine seeking, sleep timer selection and tool layout.

### Known limits
- Casting auto-next needs timing information from the TV.
- Physical NAS, TV and HDR screens were not tested.

## 0.6.0-beta2 (2026-12-31)

### New
- Style Studio grew from five to thirteen layout styles.
- Lift-to-fine seeking with a precision indicator.

### Improved
- Short 3D transitions for navigation, panels, cards and gesture feedback.
- The first tap shows the player controls immediately.
- Player tools are grouped into a compact toolbar.

### Fixed
- The chosen sleep timer stays selected while it counts down.

## 0.6.0-beta1 (2026-12-31)

### New
- True-black OLED theme and four-tab navigation.
- Configurable playback gestures.
- Four live comparison views: split, side by side, scroll and quad.
- MKV chapters, saved audio controls and more playback statistics.

### Improved
- AI enhancement rendering, SMB playback and prefetching, and playback speed.

## 0.5.1-beta15 (2026-12-31)

### New
- Real-ESRGAN x3/x4 and Real-CUGAN x3/x4 AI models.
- AI models grouped by family with search.
- Compact seek and playback controls over portrait video.

### Known limits
- The new AI models are experimental and may pause on slower devices.

## 0.5.1-beta14 (2026-12-31)

### New
- Two more Anime4K models: Upscale+Denoise x2 S and Restore Soft M.

### Known limits
- Restore Soft M does not run on 4K input; the video plays without it.

## 0.5.1-beta13 (2026-12-31)

### New
- NNEDI3 x2 AI model.

### Fixed
- Seek previews cancel outdated work instead of queueing it.
- Player resize and subtitle settings are applied only when they change.

## 0.5.1-beta12 (2026-12-31)

### New
- FSRCNN-s x2 Fast AI model.

### Fixed
- AI shader pixel offsets are applied correctly.

## 0.5.1-beta11 (2026-12-31)

### Improved
- Less memory churn in the AI rendering path and the model catalogue.

### Fixed
- Old "failed" labels in the playlist clear when you retry or move on.

## 0.5.1-beta10 (2026-12-31)

### Improved
- Less work per frame for NCNN AI models.

## 0.5.1-beta9 (2026-12-31)

### Fixed
- A crash when successive videos each started their own AI worker.
- "AI SLOW" stays visible after changing strength.
- Odd-sized videos work with Real-CUGAN.

## 0.5.1-beta8 (2026-12-31)

### Fixed
- "AI SLOW" stays visible when the strength slider moves.
- Real-CUGAN handles odd-sized edges.

## 0.5.1-beta7 (2026-12-31)

### New
- Real-ESRGAN x2 and Real-CUGAN x2 AI models.

### Improved
- Enhancement sliders are smoother.

### Known limits
- The new models are experimental; if they are too slow they pause and the video keeps playing.

## 0.5.1-beta6 (2026-12-30)

### New
- Twelve verified GPU AI models (Anime4K and FSRCNNX).
- HDR output where the screen supports it, with an HDR-style fallback elsewhere.
- Upscale, Sharpen, Vivid and HDR Remaster controls with a before/after wipe.
- New seek bar, floating toolbar and built-in player panels.

### Fixed
- HDR status no longer resets when audio starts.
- Portrait 1080p and 4K videos work with AI shaders, and shader errors recover on their own.

## 0.5.0 (2026-12-30)

### New
- Audio keeps playing in the background with lock screen controls.
- Five-band equaliser, volume boost and spatial audio detection.
- Subtitle styling, external subtitle files and optional online subtitle search.
- Decoder choice including FFmpeg for AC-3, E-AC-3, DTS, TrueHD and FLAC.
- Folder view, watched ticks and progress bars, and next-episode ordering.
- Material You colour theme and Android TV remote support.

## 0.4.0 (2026-12-30)

### New
- Favorites tab for starred devices and pinned network folders.
- Swipe for brightness and volume, swipe to seek, double-tap to skip, hold for 2x and pinch to zoom.
- Volume boost, sleep timer, repeat and A-B loop, subtitle size and media information.
- Picture-in-picture and home screen shortcuts.

### Improved
- A cleaner Network screen with tabs and pull to refresh.

## 0.3.0 (2026-12-30)

### New
- Real device names when scanning your network.
- Several network hosts or folders open in tabs at once.
- A device keeps working when its IP address changes.

### Fixed
- Devices with different identities are never merged by mistake.

## 0.2.0 (2026-12-30)

### New
- SMB, DLNA, WebDAV, FTP, SFTP, HTTP and RC Share with automatic discovery.
- Folder listings are cached so saved hosts reopen instantly.
- Share this device's videos over Wi-Fi.
- Style Studio with live preview, a new logo and HDR and AI master switches.
- Five screen resize modes and layouts for phones, foldables and tablets.

## 0.1.0 (2026-12-30)

### New
- First release: Android video player with full-screen controls and a playlist.
- Local and SMB network playback.
- HDR on supported screens and downloadable AI upscaling models.
- Five dark themes.
