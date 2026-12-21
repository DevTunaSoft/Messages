# MMT Messages — IT Project Overview

## Purpose

MMT Messages is an Android SMS/MMS app being adapted for internal use on MMT Ambulance crew devices. It is based on the open-source Fossify Messages project.

The goal is to provide crews with a simple, familiar way to send and receive texts while giving MMT IT control over protected settings, message actions, retention, diagnostics, and deployment configuration.

## What the original app provides

The current upstream-based application is a conventional Android messaging client. The repository includes SMS/MMS messaging, conversation and group messaging screens, contacts integration, notifications, message search, scheduled messages, message archiving, a recycle bin, and manual message export/import.

These are inherited app capabilities. Their presence does not mean they have been approved for crew access in the MMT build.

## MMT requirements and intended changes

### Crew messaging

- Keep essential SMS/MMS functions available, including reading and sending messages and group conversations, subject to Android and carrier support.
- Make MMT Messages the default SMS handler on managed crew phones.
- Keep the crew interface limited to the functions needed for routine texting.

### Crew restrictions

- Prevent crew users from deleting messages.
- Hide or protect settings and actions that crews should not change, including notification-related controls and SIM/device configuration entry points.
- Restrict message actions such as copying a number or blocking a sender unless an authorized IT administrator unlocks them.

### IT administrator access

- Protect administrative areas and actions with administrator authentication.
- Keep diagnostic logging available to IT.
- Hide log export from crews and require administrator authentication to export diagnostics.
- Allow IT to delete retained messages when required.

### Retention and the on-device IT archive

The project requirements distinguish two message views/retention periods:

- **Crew-facing messages:** keep at least 90 days of message history available to crews.
- **IT-only message archive:** retain a separate six-month message history on the device that crews cannot access, with access reserved for IT.

The IT archive is intended to be on the managed device, not a server-side message backend. The current repository inspection did not find an implemented six-month IT archive or the access controls needed to make one IT-only. The existing consumer app's ordinary Archived Conversations screen is not the same feature: it is an app archive available through its UI. The existing Recycle Bin is also separate and currently purges deleted items after approximately 30 days.

A technical design still needs to specify how the IT-only copy is protected, how crew access is prevented, how messages are copied into it, and how the six-month expiry is enforced. Knox controls may contribute to device lockdown, but app-level authorization and storage behavior must also be implemented and verified.

### Managed deployment

Samsung Knox is expected to help deploy the app and enforce approved device policies. Knox configuration and app behavior must be tested together on the actual MMT phone models and Android versions.

## Difference between current code and target behavior

The current repository is still largely the Fossify Messages app. Repository documentation and Android listing metadata have been renamed and rewritten for the MMT project. The reviewed code does not yet implement the core MMT-specific controls listed above, including crew deletion restrictions, IT administrator authentication, protected diagnostic export, a 90-day crew retention policy, or the separate six-month IT-only archive.

Do not treat project requirements or README text as evidence that these controls are implemented. Confirm each control in code and test it on target devices before deployment.

## Implementation and review priorities

1. Preserve reliable default-SMS behavior and core SMS/MMS functionality.
2. Remove or restrict crew-facing settings and message actions according to MMT policy.
3. Implement administrator authentication without exposing a bypass through alternate screens, intents, or Android settings.
4. Implement the distinct 90-day crew and six-month IT-only retention behavior.
5. Protect the IT archive and diagnostic logs from crew access, including after app restart and device reboot.
6. Verify Knox policy interactions, app permissions, data backups, and device replacement/reset behavior.
7. Keep the implementation lean, maintainable, and low in memory use.
8. Test each requirement on the MMT device configuration and document results before operational rollout.

## Upstream and licensing

This project is based on [Fossify Messages](https://github.com/FossifyOrg/Messages). The repository includes the upstream GPL-3.0 license; review the license and source-distribution requirements before release or broader distribution.
