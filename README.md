# MMT Messages

MMT Messages is an Android SMS and MMS app being adapted for internal use on MMT Ambulance devices. It is based on the Fossify Messages project and is intended to provide crews with a simple, reliable way to text while giving MMT IT control over protected settings and device configuration.

## Project purpose

The app is being tailored for managed crew phones. The crew experience should stay focused on reading and sending messages, with unnecessary settings and message actions removed or restricted. Device deployment and lockdown are expected to be managed through Samsung Knox.

## Planned crew and administrator controls

The current project requirements include:

- Keep the app as the device's default SMS handler so it can send and receive SMS/MMS.
- Keep the crew interface minimal and prevent crews from changing protected notification, SIM, and device-related settings.
- Restrict message deletion by crews and retain messages for at least 90 days unless an administrator deletes them.
- Require IT administrator authentication for protected actions, including diagnostics export and restricted message actions such as copying a number or blocking a sender.
- Keep diagnostic logging available to IT, with export hidden behind administrator authentication.
- Use Knox policies to support managed deployment and enforce the intended device configuration.

These are project requirements and design goals. They should not be treated as completed or verified functionality until implemented and tested on the target MMT device configuration.

## Development priorities

Changes should remain clean, lean, and easy to maintain, with low memory use on crew phones. Preserve necessary SMS/MMS behavior and Android default-SMS requirements while limiting the surface area exposed to crews. Review protected actions and Android/Knox interactions for functional and security gaps before deployment.

## Project status

This repository is an in-progress internal adaptation. It is not a public crew download or a statement that the listed controls have already shipped. Deployment, retention behavior, administrator authentication, Knox configuration, and security review must be verified before operational use.

## Upstream project

This project is based on [Fossify Messages](https://github.com/FossifyOrg/Messages), an open-source SMS/MMS application licensed under GPL-3.0. See [LICENSE](LICENSE) for the applicable license terms.
