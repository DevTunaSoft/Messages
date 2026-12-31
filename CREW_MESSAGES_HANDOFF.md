Date: 2026-12-16
Repository: https://github.com/DevTunaSoft/Messages
Branch: crew-managed-settings
Objective
Build a clean, lean SMS/MMS app for MMT crew phones managed through Samsung Knox. Preserve normal messaging while keeping crew controls limited and retaining a protected, six-month message archive.
Product requirements
- Keep this app capable of serving as Android's default SMS app. Preserve SMS, MMS, group messaging, and attachment sending.
- Preserve original photo attachments; do not resize or recompress them. Surface carrier/MMS rejection clearly.
- Keep code clean and lean: prefer the smallest maintainable implementation, avoid unnecessary abstractions and background services, and remove dead code, temporary suppressions, stale imports, and duplicated policy checks.
- Minimize memory use. Keep idle RAM and background work low. Avoid unnecessary caches, duplicate in-memory message copies, and loading large attachments wholly into memory. Stream/process attachments where practical and release resources promptly. Measure resource use where tooling/device access supports it; report measured results only.
Message archive and retention
- Maintain a separate app-private archive of incoming and outgoing SMS/MMS, independent of crew-visible inbox deletion.
- Capture messages as they arrive or are sent; do not rely only on copying the Android inbox later. Include message text, participants, timestamps, direction, and delivery status. Copy MMS attachments into private app storage and associate them with the archived message.
- Keep a rolling six months of archived messages, then prune records older than six months. Archive browsing is read-only for crews.
- Provide IT-authenticated archive search/export/deletion. Record IT deletion events without message text, attachment content/path, or full phone numbers. Make capture/retention failures visible to IT; never report success when archival failed.
- Consider one-time import of existing messages still present on the device. Document that local archives cannot survive app-data clearing, uninstall, factory reset, or privileged device access unless separately backed up.
Crew and IT controls
- Crew members must not delete messages or conversations through app menus, contextual selection, notifications, recycle-bin paths, or other in-app routes. Replace broad early-return hacks with a clear, centralized authorization policy. Internal cleanup and authenticated IT actions must continue to work.
- In the conversation overflow menu shown in the project screenshot, hide Copy number to clipboard and Block number from crews. Other actions such as adding a person or adding a number to contacts remain available as intended. Reveal the two restricted actions only after successful IT password authentication, and enforce access in the action handler as well as menu visibility.
- Keep app configuration, message archive management, diagnostics, and other restricted controls under an authenticated IT area. IT access should expire after leaving the protected area or an appropriate timeout.
- The supplied keyboard toolbar screenshot is Android/Gboard UI, not app UI. Evaluate clipboard and keyboard restrictions separately through Knox/device policy; do not claim the app can hide those system keyboard controls.
IT password handling
- Use the owner-provided IT password from the original project conversation context. Do not ask the owner to resend it.
- Never put the plaintext password in tracked source, docs, generated resources, build logs, or commits.
- Replace the existing plaintext BuildConfig.IT_ADMIN_PASSWORD approach with a salted, high-cost verifier derived at build time; compare in constant time. The owner accepts that an APK-embedded verifier can be extracted and attacked offline.
- Do not assume Knox managed app configuration can provide this password; the owner said that path is unavailable in this setup.
Diagnostics
- Provide bounded, rotating, local diagnostics accessible to IT. Track send/receive outcomes, MMS failures, archive failures, notification events, app errors, and IT deletion events.
- Never log message bodies, attachment data/paths, or full phone numbers. Keep memory and disk use bounded.
Current repository state and known problems
The working tree contains partial, uncommitted changes. Review the full diff before editing. At the last inspection there were modifications in build configuration, settings, thread activity, adapters, context deletion helpers, notification handling, and SMS receivers, plus this handoff document.

Known issues from the partial work:
- Build configuration currently adds a plaintext IT password to BuildConfig when supplied; replace it with a verifier before release.
- ThreadActivity.kt contains temporary unconditional returns in delete paths. Remove these hacks and implement the centralized crew/IT policy.
- Context.kt deletion guards may block IT deletion and internal cleanup; replace with explicit authorization/context.
- Existing image-compression bypass and unlimited MMS size behavior need clean implementation and verification that the original URI is sent.
- The current IT settings gate is incomplete. Review all crew-visible settings, including notification/lock-screen settings.
- "Copy number" and "Block number" in the conversation overflow menu need the IT-only behavior described above. Guard callbacks as well as visibility.
- The separate six-month archive, attachment copying, IT archive access, diagnostic export, and retention cleanup are not implemented merely by the current UI/deletion changes.
Work and verification instructions for Hermes
1. Inspect the complete repository state, branch, handoff, source flows, and diffs before making changes. Preserve valid work and verify this document against the code.
2. Implement the requirements in small coherent steps. Keep changes minimal, maintainable, and low in memory/background overhead. Remove temporary hacks and dead code instead of adding layers around them.
3. Build the appropriate flavor and run meaningful available checks. Test SMS/MMS, group MMS, original attachment fidelity, archive capture and six-month cleanup, crew deletion blocking, IT deletion, menu gating, password handling, diagnostics redaction/export, and resource usage where the environment allows.
4. Validate Knox behavior on actual managed hardware when available. Clearly mark anything that cannot be verified without Knox or a device.
5. Review the final diff and build outputs for correctness, unintended scope, memory overhead, and plaintext secret leakage. Do not invent tests or claim checks passed when they did not.
6. Do not push, merge, or publish. Finish in a reviewable, buildable state and report actual completed work, checks, measurements, and blockers.
