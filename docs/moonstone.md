# KREATIV Studio 0.1.11 • Moonstone preview

This build uses the existing Android app. The floating editor opens for ordinary artworks. The Atelier, lessons and Mentor retain their existing layouts. The separate preview package is com.kreativstudio.app.moonstone and has its own local gallery. Keep the original installation and its project files.

## First painting

1. Choose **Open Olivia’s private preview** on the welcome screen.
2. In **Quick start**, select **Wildflower**. It opens a new copy of the sample watercolor with a locked base and a blank Paint layer. Select **New canvas** for plain paper instead.
3. The owl opens the Studio menu. The brush puck opens size, opacity and smoothing. The color puck opens the HSV sliders, HEX entry and project swatches. Select the brush in the toolbar to change tools or recall presets.
4. Select a thumbnail to make its layer active. Tap the active thumbnail again for options. Unlock the Wildflower layer to adjust the image, or keep it locked while painting above it.
5. Tap the T, choose placement and tap the artwork. Return to the T menu to edit existing text. The ruler opens the straightedge and guides. Release the straightedge there to resume freehand drawing.
6. Open **Workspace** to change colors, mirror the side controls or enable a neutral surround. The owl menu can hide the controls. Tap the eye to restore them. On small screens, swipe along the tool row to reach more controls.
7. Save locally, then export an editable project and a PNG from the owl menu. Exported projects include placed images. Reference attachments remain links. Retain external files independently.

## Preview boundaries

- The sample is a regenerated study based on the mockup. Layer previews reflect project contents. Device aspect ratio, font scaling, cutouts and system bars change the layout.
- This locally signed debug preview has no private Firebase configuration. Google sign-in, cloud backup and cloud Mentor require a separately configured build. Never uninstall another build to resolve a signature mismatch.
- The drawing engine preserves editable stroke elements, with raster regions for placed photos, fills and smudges. Region fill and smudge are limited to 8 megapixels. Photos are decoded at up to 2048 pixels on the long side. PNG output has a 4096-pixel maximum side. Check exported artwork before print.
- The updated renderer composites by layer order. Older files that interleaved drawing on different layers can look different. Test copies before migrating originals. Older app builds do not understand all new project fields.
- Workspace themes use a common layout. Full Sketchbook Pro and Photoshop feature parity remains open, including advanced masking, PSD and layered TIFF exchange, custom texture brushes, complex type layout, and frame animation.

## Engineering checks

Use a JDK, Android SDK platform 37.0 and build tools 36.0.0. Run the following from the project root.

```sh
./gradlew -PmoonstonePreview assembleDebug testDebugUnitTest compileDebugAndroidTestKotlin
```

The standard Android build omits the preview flag. Android UI tests use Robolectric native graphics. Screenshots are written to app/build during a fresh test run. Run connectedDebugAndroidTest on a disposable device profile with a fresh gallery before release.

On real hardware check the cover display, unfolded display, keyboard, high font scale, TalkBack, two-finger navigation, palm contact, fast pen strokes, repeated fold changes during text entry, sustained 4K drawing, low storage and process interruption. Verify cloud revision conflicts and recovery with two test devices on a staging Firebase project. New uploads use separate revision objects and compare the Firestore pointer before updating it. Review storage retention before enabling production uploads. No cloud rules or services were deployed.
