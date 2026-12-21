# MMT Messages

**Simple, managed SMS and MMS for MMT Ambulance crew devices.**

MMT Messages is an Android messaging app being adapted for MMT Ambulance's managed crew phones. It builds on the Fossify Messages open-source SMS/MMS application and is being shaped around a practical goal: make routine crew texting straightforward while keeping administrative settings and sensitive actions under IT control.

> **Project status:** This is an in-progress adaptation. The MMT controls and policies below describe the approved project direction; they are not all implemented or verified yet.

## Why MMT Messages

Crew phones need dependable everyday texting without exposing a large set of settings that crews do not need to manage. MMT Messages is intended to provide a focused SMS/MMS experience that fits MMT's managed-device environment and supports a consistent configuration across issued phones.

## Crew messaging

The app is based on an SMS/MMS messaging app and is intended to support the normal Android messaging workflow:

- Read and send SMS and MMS, including group conversations, subject to Android and carrier support.
- Use the app as the phone's default SMS handler.
- Keep the crew-facing experience focused on conversations and essential message actions.
- Avoid unnecessary prompts, settings, and controls that make routine texting harder.

## MMT-specific management goals

The adaptation is being designed around requirements that are different from a general consumer texting app:

### Focused crew access

Crew members should be able to use messages without changing protected app or device configuration. Settings related to notifications, SIM, and device administration are intended to remain under IT control.

### Protected message actions

Crew access to destructive or policy-sensitive actions is intended to be restricted. This includes preventing crew deletion of messages and placing actions such as copying a phone number or blocking a sender behind IT administrator authentication.

### Retention and IT diagnostics

The intended policy separates crew-facing history from the IT-only on-device archive: crews should have at least 90 days of message history available, while IT should have a separate six-month archive that crews cannot access. This archive is not a backend service. Its implementation and access protections still need to be built and verified. Diagnostic logging is intended to help IT investigate app and device issues; exporting those logs should require administrator authentication.

### Managed deployment

Samsung Knox is expected to support deployment and enforcement of the approved device configuration. App behavior and Knox policy must be reviewed together on the target MMT devices.

## Design and engineering priorities

MMT Messages is being developed with these priorities:

- **Lean and efficient:** keep code straightforward and minimize memory use on crew phones.
- **Reliable Android messaging:** preserve the permissions, roles, and system behavior required for an Android default SMS app.
- **Controlled access:** make protected settings and actions available to authorized IT staff while keeping the crew workflow simple.
- **Reviewable security:** verify access control, retention behavior, logging, and Knox interactions before operational deployment.

## What has changed so far

The repository's project documentation and Android listing metadata have been updated to identify the app as MMT Messages and explain its internal MMT purpose. The underlying app is still being adapted; the project description does not claim that the planned crew restrictions, administrator authentication, retention controls, or Knox enforcement are already complete.

## IT project details

See the [IT Project Overview](docs/MMT_IT_PROJECT_OVERVIEW.md) for the inherited Fossify Messages capabilities, MMT-specific requirements, retention design, security considerations, and current implementation status.

## Upstream and license

MMT Messages is based on [Fossify Messages](https://github.com/FossifyOrg/Messages). The upstream project is licensed under the GNU General Public License v3.0. See [LICENSE](LICENSE) for the license that applies to this repository.

---

**Intended audience:** MMT Ambulance IT and authorized internal stakeholders. This repository describes an internal project and is not a public crew download or a deployment-ready security certification.
