# Contributing to BuildX Smart Guard

Welcome! Smart Guard is an educational environmental monitoring prototype. Students can contribute to firmware, Android, the web dashboard, documentation and tests. It is not certified safety equipment.

## Start here

1. Read [the README](README.md), [build instructions](docs/BUILD_INSTRUCTIONS.md) and [test report](docs/TEST_REPORT.md).
2. Open or comment on an issue describing the improvement, so other contributors can coordinate.
3. Fork or clone the repository and create a focused branch from the default branch.
4. Keep changes small, document the expected behaviour and test the affected component.
5. Open a pull request with the problem, change, test results and any limitations. Ask a teammate to review it.

## First contribution ideas

- Improve Arabic/English text or accessibility in the web demo.
- Add a reproducible test case for a telemetry parser boundary condition.
- Review the hardware wiring guide against the actual board and document verified corrections.
- Reproduce a firmware build problem and report the board, dependency versions and exact error.

## Local checks

Run commands from the repository root unless indicated otherwise. Use the prerequisites in the build guide.

| Component | Command |
|---|---|
| Web | `cd web && npm ci && npm test && npm run build` |
| Firmware host logic | `cd firmware/tests && g++ -std=c++17 -I../BuildX_Smart_Guard test_logic.cpp -o /tmp/sg-test && /tmp/sg-test` |
| Android | `cd android && ./gradlew testDebugUnitTest` |
| Cloud Functions | `cd backend/functions && npm install && npm test` |

Use a separate local environment for testing. The web demo at `/demo` and the Android demo mode are useful without production cloud credentials. Do not deploy, provision a live device or change production data as part of routine contribution testing.

## Safety and privacy

Never commit service-account files, tokens, private keys, Wi-Fi passwords or personal data. Do not test gas or smoke sensors by creating hazardous conditions; follow the hardware acceptance guide and use safe, supervised methods. Report potentially unsafe behaviour without weakening local alarm protections. State clearly whether a change was tested in simulation, on a real device, or not yet tested.

## Collaboration

Give credit only to actual contributors. If you pair-program with another student, record their contribution with their consent and the correct Git commit attribution. Review another contributor's work constructively and explain what you tested.

Thank you for building with BuildX HUE.
