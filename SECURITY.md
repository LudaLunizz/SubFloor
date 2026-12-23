# Security policy

## Reporting a vulnerability

Please report it **privately**, not in a public issue.

Go to the **Security** tab of this repository, choose **Report a vulnerability**, and fill in the form. Only you and the maintainer can see the report.

Can't use the form (for example in a private repository)? Write to hello@ludalunizz.com instead, with "Security" in the subject.

Please include:

- what happens and why you think it is a security problem,
- the steps to reproduce it,
- the SubFloor version (the commit or release) and your system.

You will get an acknowledgement as soon as I see the report. For a verified problem I aim to have a fix released within about 90 days, and I will tell you if it will take longer. If you want to be credited in the release notes, say so.

## Supported versions

Only the latest release (or the latest `main`, while there is no release) gets security fixes.

## What is in scope

- The Android app (`src/`, `assets/`): it records the microphone only between **Start** and the next tap, and writes WAV files, photo copies, the PDF report and the ZIP into its own app folder (`Android/data/tech.subfloor/files/`).
- The app has no network permission. A way for it to send data off the phone, or to read or write outside its own folder, is in scope.
- The JavaScript bridge between the WebView and Java (`Main.java`): a way for page content to reach files or functions it should not.
- `build.sh` and `tapper/make_tapper.py`, if they could run code from outside the repository.

## What is not a vulnerability by itself

- Anyone who can open the phone (or plug it into a PC with USB debugging on) can read the recordings and reports in the app folder: they are not encrypted.
- Wrong or misleading results (a hollow tile marked solid, or the reverse). SubFloor is a screening aid; that is a bug, not a security problem.
- The SHA-256 list in the report shows whether files changed after the report was made; it does not prove who made them or when.

## Disclosure

Please give me the time above before you publish details. When a fix is released I will publish a GitHub security advisory that names the affected versions.
