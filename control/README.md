# control

Library for the cursor, the view, and the physical input of a remote desktop on
Android 17 and later.

- Mouse and trackpad, with pointer capture.
- Physical keyboard, including input methods which compose text.
- Touch screen, as touches or as the left mouse button.
- Cursor-following viewport with 1:1, fit, and stepped zoom, which takes the
  system bars, cutout, and rounded corners into account.
- Toolbar for actions.
- Deduplicated/coalesced pointer events.

It is MIT-licensed. See [ARCHITECTURE.md](./ARCHITECTURE.md) for how it works.

### Usage

It depends on Java 21 and the Android SDK (but most of it is pure Java).

```bash
# run the test suite
./gradlew :control:test

# build the library
./gradlew :control:assembleRelease
```
