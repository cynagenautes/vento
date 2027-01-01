# `control` — the cursor, the viewport, and what moves them

This library owns the cursor and the view of a remote desktop, and turns a real
mouse, a trackpad, a keyboard and a touch screen into what a remote desktop is
sent. It knows nothing about any protocol, about the app around it, or — outside
the adapters named at the end of this document and the drawing in `ui` — about
Android, and the model runs on a plain JVM under a virtual clock, which is how it
is tested.

It began as a re-implementation of the touchpad-style gestures of RealVNC Viewer
for Android, with its on-screen keyboard and mouse buttons. Those are gone: it is
for a device with a keyboard and a trackpad of its own, on Android 17 or later,
where the system recognises the trackpad's gestures itself. What is left of the
original is the viewport and the cursor, and "the original" below is that viewer.

## The model

The remote desktop is a framebuffer of `W × H` pixels. The viewer shows a
rectangular window onto it, scaled uniformly:

```
screen = desktop × scale + origin
```

The **cursor** is owned by the client. It has a position in desktop pixels,
clamped to `[0, W-1] × [0, H-1]`, and it is the client that decides where that
position goes; the remote machine is only ever told the result, as an absolute
position.

**The view follows the cursor.** After every movement of the mouse, the viewport
is re-centred on the cursor and then clamped to the desktop bounds. In the
interior of the desktop the clamp is inactive, so the cursor sits exactly at the
centre of the window and the desktop slides underneath it. Near a desktop edge
the clamp saturates and the cursor slides off the centre towards that edge
instead. There is no special case for "cursor near the edge": it falls out of the
clamp. A desktop that fits its window does not slide at all.

A **finger** is the other way round: it says where it is, so the cursor goes to it
and the desktop stays put (`CursorController.pointAt`).

## Scale

- Maximum scale is `2 × floor(display density)`.
- Minimum scale is the one that fits the whole desktop in the window, or the whole
  number just below it where there is one within 15%: a small border rather than a
  slight enlargement.
- Every requested scale is quantised to **1/128**.
- If the resulting desktop width lands within **±4%** of a "nice" width, it snaps
  to it: whole multiples up to `floor(density)`, fit-width, and fit-height. A whole
  one comes first, and a fit keeps its own place only where it is *below* the
  whole one and nearer. The original took the last of them in reach, so a desktop
  a status bar shorter than its window had no 1:1 at all: fit-height is 3% above
  it and took its place, blurred, and with the width overflowing by a strip that
  then panned.

The zoom buttons step through a sorted ladder, rebuilt whenever the framebuffer or
the window changes size: `1.0, 0.66, 0.66², …` down to the fit scale, plus 1.5,
2.0, fit, fill and the minimum, each snapped as above and no two the same. A host
may add rungs, by handing over sizes worth fitting — one monitor of several, say.
The rung is re-derived from the current scale on every change.

## The shape of the window

**Insets** shrink the window onto the desktop: the content rectangle is the window
minus whatever covers it, and everything above works on that. An input method's
window is one.

**Edges** do not shrink anything; they say what is over the window's own edges, the
bars and cutout apart from the corner radii. Where the whole desktop fits clear of
them it rests there, as near the middle as that allows, and stays. Being clear of
the corners on one axis is enough, since a picture that starts a radius in from
the sides is under no arc at any height; that is how the app's *avoid rounded
corners* size keeps the full height.

**Pan margins** are for a desktop that does not fit there, and are off by default:
room to slide the picture past its own edge, leaving blank beside it, so that the
edge can be brought out from under the obstruction. A margin is a distance from
the edge of the window rather than an amount of travel, so blank that is already
there counts towards it.

**The picture does not jump when the window changes shape.** Where the cursor holds
the picture, the origin is `clamp(contentCentre − cursor × scale)`, so when the
content centre moves, either the cursor moves or the desktop does;
`CursorController.setInsets` picks the cursor. Where nothing holds it, the desktop
is centred in the *view* and pushed inside the content rect only as far as it must
be.

## What goes out

The first event of a movement goes at once and the rest at least 8 ms apart, each
with everything since the last — a button change flushes immediately, so a click is
never delayed — and an event whose position **and** buttons are identical to the
last one sent is dropped. The interval is not the display's frame, since the display
may have been slowed down to save power, and the host asks for the captured
pointer's events unbuffered for the same reason. Both are safe only because the protocol
is absolute: a dropped duplicate cannot lose distance the way a dropped relative
delta would.

Every producer of button presses has a mask of its own (`newButtonSource`), and
the far end is told the union. With one mask the last writer wins, and a tap on
the screen would release a button the mouse is dragging with.

Everything held down is held down *there*: a button or a key that is down when the
session leaves the screen never gets its release, so a host cancels the mouse, the
keyboard and the fingers when it does.

### A far end that owns the cursor

Some servers do not want to be told where the pointer is, only how far it moved —
QEMU's, in practice, whenever the virtual machine's mouse is an ordinary PS/2 one.
The mode is announced by the server, and it turns off the model above: the deltas
go out as deltas, the position stands still, and the viewport follows nothing.

- **A delta is still divided by the scale**: the picture is this end's fact whoever
  owns the pointer.
- **The fraction is owed, not lost.** The wire carries whole pixels and a careful
  movement is a stream of deltas each smaller than one; the remainder is kept and
  paid out on a later frame.
- **The dedupe inverts**: a second delta identical to the first is a second real
  movement.
- A finger does nothing, since the far end cannot be told where to put its cursor.

## A mouse, or a trackpad

`PhysicalMouse`. The same thing here, because Android makes them one:
`View.requestPointerCapture()` delivers **relative** motion and stops the local
pointer leaving the window, and from Android 17 a captured trackpad's gestures are
recognised by the system and reported as a mouse's motion and a wheel
(`POINTER_CAPTURE_MODE_RELATIVE`, the default). It moves
50 pixels for a millimetre there, whatever the system's pointer speed is.

Capture ends on every focus loss and there is no callback offering it back, so it
is re-requested on every focus gain. The uncaptured path is kept, and derives
deltas from successive positions; there a trackpad's two-finger scroll is a fake
finger, told apart by its classification.

**The fingers themselves**, by default (`Touchpad`, `Config.touchpad`). Android's
recognition cannot be adjusted by an app, and it takes a finger landing within 8 mm
of the left or right edge for a palm, does not follow one along the bottom, and has a
right button 20 mm wide. So the trackpad is captured with
`POINTER_CAPTURE_MODE_ABSOLUTE` and recognised here, in millimetres: one finger
moves, two scroll, a tap is a click, and a push of the pad is the right button with
two fingers or in the lower right (the right half, the bottom 30%), the middle one
with three, and the left one otherwise. It moves and scrolls by what the system does.
A push does not move the cursor until the finger has clearly gone somewhere, a thumb
resting at the bottom is not a second finger, and one that lands just after a key is
held back. It drives `PhysicalMouse`, so all below is the same.

Buttons come from `MotionEvent.getButtonState()` as a whole mask, which is why
`MouseSink` takes a mask, and include back and forward. The wheel accumulates in
notches, so a trackpad or a high-resolution wheel produces the same clicks per
turn as a detented one. Where the far end's wheel is finer than clicks, as RDP's is
(`Config.fineScroll`), the fractions go as they are, in 120ths of a notch.

## A keyboard

`PhysicalKeyboard`. The rule is one sentence — **a printing key sends the character
the device's own layout produces for it, and a non-printing key sends the keysym
for its position**.

- **The lock keys are not forwarded.** They are applied to the character here.
  Sending them too applies them twice and leaves two lock states to drift apart.
- **Ctrl and left Alt are masked out of the character lookup**, so Ctrl+C is `c`
  with `Control_L` held. A layout asked about Ctrl+C usually answers with nothing.
  Right Alt is *not* masked out: on a PC layout it is AltGr and the character is
  the point, and `ISO_Level3_Shift` goes out beside it. Where the layout has
  nothing on the third level the key falls back to its own character.
- **The keypad is its own set of keysyms**, chosen by the Num Lock state.
- **Left and right modifiers are different keys.**
- **A dead key** goes out as the X11 dead key, and the far end composes it.
- **An auto-repeat re-sends the keysym the key went down with**, not the one its
  current modifiers imply: holding `a` and then pressing Shift would otherwise
  overwrite the far end's held-key entry with `A` and leave `a` down for ever.
- `reserved` is the list this client keeps for itself: Back above all, plus the
  volume and media keys and the lock keys.
- Android's keycodes grow with each release and are not in keyboard order — F13 is
  326, where F12 is 142 — so the held-key table is grown to fit.

**Positions.** The above is for a far end that is told characters. RDP's keyboard is
positions, and both RDP backends turn a character back into the US key it is on, so
for those (`Config.keyPositions`) a character key sends the US keysym of *where it
is*, from the kernel's number for it: neither Shift nor this device's layout has a
part in it, and what reaches the wire is the key's own scancode. The lock keys are
forwarded there, since the far end is the one applying them. An event with no
position, such as an injected one, still sends its character.

**The keys the system keeps.** Meta never reaches an app, alone or in a chord, nor
does the likes of Alt+Tab, unless the window asks for them with
`setKeyboardCaptureEnabled` (Android 17, and a permission granted at install),
which the host does for `Config.keyboardCapture`.

### An input method

By default there is none: the host takes every key before the input method does
(`View.dispatchKeyEventPreIme`, for `Config.keysBeforeIme`), since the far end has
its own. An input method keeps the shortcuts that switch it, Ctrl+Space among
them, and a Japanese keyboard's conversion keys, and nobody further on sees them.
The host keeps it away from the window altogether (`FLAG_ALT_FOCUSABLE_IM`), since a
captured pointer's events go by way of it as well.

With that off, `ui/TextInput` and `input/TextDelta`. A key goes to the input method
before it comes to the view, and one that composes keeps it and answers with text,
so the session is an editor with no document behind it. An input method revises its composing
region by sending it again in full, so `TextDelta` keeps what was sent and emits
the *difference*: common prefix kept, the rest of the old region backspaced, the
rest of the new one typed. `setComposingRegion` is refused, a deletion ends the
region, the clipboard key types the clipboard out, and a committed newline is
Return. Every call in and every keysym out can be traced with
`adb shell setprop log.tag.TextInput VERBOSE`.

The on-screen keyboard is never asked for.

## A touch screen

`TouchPanel`. What is touched is what is under the finger, and nothing here
recognises a gesture.

- **Where the far end has a touch panel** (RDP's input channel, where the server
  opens it) every finger goes to it as it is, and a tap, a scroll, a pinch or a
  long press is its business.
- **Where it has none**, the first finger is the left button at the point it is on,
  so a tap is a click and a stroke is a drag. Any other is ignored.

Which of the two is decided when the first finger goes down and kept until the last
is up. A finger that lands beside the desktop is ignored until it lifts, and one
the system decides was a palm is cancelled rather than lifted.

## The toolbar

`Toolbar`, drawn by `ui/Chrome`. Disconnect, connection info and the two zoom
steps, in a column on the left or right edge over the desktop, with a grip under
them. It is dragged by the grip or by any button, up and down and across to the
other edge: it changes sides when the pointer crosses the middle.

- **44 dp buttons and a 24 dp grip, which is 200 dp**, because the side edges are
  where the system's back gesture is and `setSystemGestureExclusionRects` is
  honoured up to 200 dp per edge. The rects are the host's to set.
- **Flush to its edge**, and held off the top and the bottom, which is where a bar
  or a cutout is.
- **Buttons fire on release**, on the item they started on. Moving more than 8 dp
  is a drag and abandons the press.
- **The mouse presses it too** (`ToolbarMouse`). A captured pointer has no position
  but the one drawn for it, so a left press with the drawn cursor over the toolbar
  is taken on its way to the desktop. What the toolbar covers is reached by moving
  the toolbar.

## Layout

| | |
|---|---|
| `Viewport` | scale, origin, the centre-and-clamp rule, snapping, the zoom ladder, insets, edges, the pan margins |
| `CursorController` | cursor position in desktop pixels, button state, event coalescing and deduplication |
| `input/Config` | every tunable |
| `input/PhysicalMouse`, `input/WheelSteps` | a mouse or trackpad: relative motion, the button mask, the wheel |
| `input/Touchpad` | a trackpad's fingers → a mouse's motion, buttons and wheel |
| `input/PhysicalKeyboard` | keycode + modifiers → keysym, held keys, repeat, the keys we keep |
| `input/TouchPanel` | fingers, as touches or as the left button |
| `input/Toolbar`, `input/ToolbarMouse` | the toolbar: geometry, pressing and dragging it |
| `input/Keysym` | X11 keysyms, and the Unicode and Android-keycode mappings onto them |
| `input/MouseSink`, `input/KeySink` | what the input layer emits. `KeySink` carries a key **id** as well as a keysym, because a release names a key |
| `input/TextDelta` | an input method's composing region as a difference |
| `input/Scheduler` | timers behind an interface, so the stack runs on a virtual clock |
| `ui/Chrome`, `ui/KeyIcons` | the toolbar and the cursor become ink |
| `ui/TextInput` | an input method turned into keysyms |
| `ui/Hud` | the debug readout's box, with the lines left to the caller |

Two rules hold this shape. **Nothing here may depend on an app or on androidx**:
the build is its own, so a reach outward is a resolution failure rather than a
convention. And **the decisions live off Android**: where a class has to meet the
platform it meets it in one method at its edge — `TouchPanel`, `PhysicalMouse` and
`PhysicalKeyboard` unpack a `MotionEvent` or a `KeyEvent` and call the same methods
the tests call, and `AndroidScheduler` is a `Handler` behind `Scheduler`.
