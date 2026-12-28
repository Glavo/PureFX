# System test baseline

The suite tracks [OpenJFX 27.0.1.1-ga](https://github.com/openjdk/jfx27u/tree/9f42a138279b6666543a6863dcd7c0fc24cc8171/tests/system).
The reference checkout is only needed to update imports. Gradle builds the
tests from the sources in `internal/purefx-system-tests`.

Each test class runs in a separate JVM. Use a visible desktop and avoid
interacting with the windows during a run. The aggregate task runs core and
launcher tests when `-Ppurefx.system.test=true` is set. Add
`-Ppurefx.robot.test=true` for Robot tests, which control the mouse and
keyboard and can read screen pixels.

```sh
bash gradlew :purefx-system-tests:test -Ppurefx.system.test=true --configuration-cache
bash gradlew :purefx-system-tests:coreSystemTest -Ppurefx.gpu.backend=d3d11
bash gradlew :purefx-system-tests:launcherSystemTest
bash gradlew :purefx-system-tests:robotTest -Ppurefx.robot.test=true
```

The 385 upstream Java sources under `src/test/java` include 295 retained
files, 21 with WebView, media or JSObject dependencies and 69 tied to
retired native backends. Five local files cover extended header bars,
Robot capabilities, popup windows, Wayland transparency and connection shutdown.
Including the 94 application sources, the system project builds 394 Java
source files. The native exclusions comprise
64 Monocle sources, three GTK version probes, MacPasteboardTest and
WinTextRangeProviderTest.

## Coverage by desktop

Each cell shows passed / failed / skipped per backend. These totals combine
runs across the port. For a repeated class, only its latest complete JUnit
XML counts. The wave tables preserve earlier failures and focused reruns.
Windows Robot coverage is limited to the visual classes listed in Wave 5.

| Desktop | Backends | Core | Launcher | Robot |
| --- | --- | --- | --- | --- |
| Windows x64 | SW, D3D11, Vulkan, GL | 435 / 0 / 13 | 60 / 0 / 1 | 11 / 0 / 0 (focused) |
| Linux X11 | SW, Vulkan, GL | 396 / 0 / 52 | 61 / 0 / 0 | 357 / 0 / 60 |
| Linux Wayland | SW, Vulkan, GL | 393 / 0 / 55 | 61 / 0 / 0 | 63 / 0 / 354 |
| macOS | SW, Metal, GL | — | — | — |

## Wave 1

The initial run covers the 15 existing source files and six new ones,
including the upstream screenshot helpers, platform thread checks and CSS
image cache collection. The only upstream `memoryleak` test,
`JSCallbackMemoryTest`, requires WebView and is outside this port.

| Windows x64 | Suite | Passed | Failed | Skipped |
| --- | --- | ---: | ---: | ---: |
| SW | Core | 25 | 0 | 0 |
| SW | Launcher | 1 | 0 | 0 |
| D3D11 | Core | 25 | 0 | 0 |
| D3D11 | Launcher | 1 | 0 | 0 |

The first SW run timed out waiting for the JFXPanel mouse event and the
initial stage to show. Both passed on an unchanged rerun and on D3D11.
No timeouts or assertions were relaxed.

## Wave 2

57 more sources cover public APIs, accessibility, Swing, stages, snapshots,
3D and text. WebView-based Swing tests and the Monocle focus test are excluded.

| Platform | Pipeline | Passed | Failed | Skipped |
| --- | --- | ---: | ---: | ---: |
| Windows x64 | GL | 314 | 0 | 7 |
| Linux X11, Xvfb and Openbox | SW | 292 | 0 | 29 |

The regression cases exposed the following issues.

- Final-line caret and selection bounds included leading beyond the text height.
- Window teardown could touch a closed IME, refocus a closing owner or leave
  a transient dialog visible. Minimized Win32 windows saved the icon bounds.
- Eager Win32 Unicode clipboard writes contended with OLE ownership changes.
- X11 configure events could restore an old size. Unmapped windows also
  needed their initial size applied before the window manager took control.
- Forty D3D11 snapshot cases lost tiles at the configured texture limit.
  The GPU limit now accounts for padding independently of the content limit.
- A simultaneous CSS class initialization in the application and test threads
  deadlocked during StyleMemoryLeakTest. Each property now registers its own
  accessor without triggering initialization of the others.

The first Linux run used a headless-only JDK. Swing and clipboard tests require
a desktop JDK. Use Xvfb with a window manager and install libxcb-xtest0 for
Robot. A full JDK 25 was used for the results above.

### Conditions inherited from upstream

- RestoreSceneSizeTest, HideIconifiedTest and SizeToSceneTest exclude Linux.
  StageAtTopPositionTest requires macOS. ClipboardTest has a Windows-only case.
  The three UIRender tests require Linux or Windows.
- VirtualFlowMemoryLeakTest requires a screen reader on Windows or macOS.
  MultipleScreensTest needs more than one display. ScreenTest requires a
  screen change notification. ShowAndWaitTest has a printer-dependent case.
- The three light tests and MeshManagerCacheLeakTest require SCENE3D.
  ChildStageLocationTest and one mesh cache test opt into unstable.test
  (JDK-8176776 and JDK-8201763). ExtendedHeaderBarTest requires EXTENDED_WINDOW.

## Wave 3

27 additional launcher sources and 94 application sources exercise the
two-JAR JavaFX manifest, startup, preloaders, classpath launch, JPMS access
checks, reflection, JavaBeans, FXML and scripting. The two script applications
provide their own ScriptEngineFactory implementations and run without Nashorn.
All of testapp5 (five JavaScript callbacks) and testapp7 (WebView storage
and threading) require javafx.web. They remain outside this historical baseline.

Linux X11 SW passed 61 launcher tests with zero failures or skips.
The missing-display child is Linux-only. It explicitly selects XDG and
removes both display variables so the test exercises desktop startup failure.
Unspecified Glass selection still falls back to the headless platform.

## Wave 4

92 sources exercise shared engine internals. GTK version probes, Monocle
drivers, the native Mac pasteboard and Windows accessibility shims are
outside the port. NullCCLTest and SceneGraphHTMLEditorTest require WebView.

- WinTimerTest is Windows-only. Its stop operation now waits for the active
  callback without blocking pause. InitialWindowSizeTest excludes Linux.
- SystemMenuBarTest requires a supported system menu. PNTMeshVertexBufferLengthTest
  requires SCENE3D. QPathTest requires unstable.test (JDK-8328222).
- TextHitInfoTest and TextLayoutTest require specific Arial or Tahoma faces
  for reference metrics. TextLayoutTest also includes OS-specific cases and
  retains the upstream JDK-8087615 exclusion.
- SceneGraphThread4Test timed out during an initial X11 SW run. It passed
  the subsequent SW and Vulkan runs without changing its timeout.

| Platform | Pipeline | Suite | Passed | Failed | Skipped |
| --- | --- | --- | ---: | ---: | ---: |
| Linux X11 | SW | Core | 396 | 0 | 52 |
| Linux X11 | SW | Launcher | 61 | 0 | 0 |
| Linux X11 | Vulkan | Core | 396 | 0 | 52 |
| Linux X11 | Vulkan | Launcher | 61 | 0 | 0 |
| Linux X11 | GL | Core | 396 | 0 | 52 |
| Linux X11 | GL | Launcher | 61 | 0 | 0 |
| Linux X11 | SW | Core, focused rerun | 4 | 0 | 0 |
| Linux X11 | Vulkan | Core, focused rerun | 4 | 0 | 0 |
| Windows | SW | Core, first run with Wave 4 | 429 | 6 | 13 |
| Windows | SW | Core, focused rerun | 19 | 1 | 4 |
| Windows | D3D11 | Core, including snapshot rerun | 167 | 1 | 4 |
| Windows | D3D11 | Launcher | 59 | 1 | 1 |
| Windows | Vulkan | Earlier core run, interrupted class loading | 311 | 2 | 6 |

A concurrent rebuild removed a class while FocusedWindowNativeTest was
running. The isolated rerun passed. Rebuilds must use separate work trees
while the workers are running. QuadraticCssTimeTest exceeded 800 ms during
concurrent runs. A classpath launch on D3D11 also exceeded 15 seconds.
The limits are unchanged. The Windows SW run additionally exposed failures
in WinTimerTest, PangoTest and three TextLayoutTest cases. These passed after
the timer and text fixes.

The Unicode sweep exposed recursion in Khmer split vowels. Text layout now
preserves nominal advances and fallback slots for simple system text.
The engine suite also caught a timer stopping while a callback was active.

## Wave 5

The 99 imported Robot sources cover input, layout, popups, Swing embedding,
3D projection, pixel values and painting. The test harness keeps thread and
argument validation active even if input injection is unavailable.

### Defects found by the Robot suite

- XDG key events used host key numbers. The new mapping covers Escape,
  Enter and editing keys. Scene detachment now sends the missing mouse exit.
  Wheel deltas and IME composition handling match Glass expectations.
- Popup triggers on non-Windows desktops were reported twice. XTEST button
  transitions also needed distinct timestamps for reliable double clicks.
- X11 size hints lost explicit positions when constraints changed. Disabled
  owners could take focus from the remaining modal dialog on close.
- Fonts without OS/2 height fields now measure x and H outlines. The previous
  cap height estimate put an extra line on a page in TextArea.
- Software rendering now clips and projects camera-parallel planes, and
  uses grayscale antialiasing for translucent text.
- At 150% scaling, the projected shape cache could exceed the GPU texture
  limit and fail in NGShape. The intermediate texture now fits the renderer
  limit without changing the projected bounds.
- Canvas restored texture filtering before queued GPU draws reached the
  sampler. Vulkan and GL returned 0x929292ff instead of white with smoothing
  disabled. Quad batches now retain the filter selected at draw time.
- DatePickerTest could pass while a detached popup threw an exception on
  the FX thread. Focus changes tolerate a missing input method owner.
  PopupTest covers this case without a window manager.

### Validation runs

Counts below refer to individual invocations. Focused reruns overlap earlier
runs and cannot be added to the full-suite totals. A dash in the results
means that the corresponding matrix job has not been verified locally.

| Desktop | Backend | Suite | Passed | Failed | Skipped |
| --- | --- | --- | ---: | ---: | ---: |
| Linux X11 | SW | Robot before fixes | 338 | 20 | 60 |
| Linux X11 | SW | Robot, focused rerun | 24 | 0 | 1 |
| Linux X11 | SW | Full Robot before map notification fix | 351 | 6 | 60 |
| Linux X11 | SW | Region backgrounds and borders after fix | 110 | 0 | 7 |
| Linux X11 | SW | Position, iconification and insets after fix | 10 | 0 | 1 |
| Linux X11 | Vulkan | Position, iconification and insets after fix | 10 | 0 | 1 |
| Linux X11 | SW | DatePickerTest after focus fix | 1 | 0 | 0 |
| Linux X11 | Vulkan | Robot, focused | 57 | 0 | 5 |
| Linux X11 | GL | Robot, focused | 57 | 0 | 5 |
| Linux X11 | Vulkan | Robot before filtering fix | 356 | 1 | 60 |
| Linux X11 | GL | Robot before filtering fix | 356 | 1 | 60 |
| Linux X11 | Vulkan | Canvas, image paint and rectangles after fix | 8 | 0 | 0 |
| Linux X11 | GL | Canvas, image paint and rectangles after fix | 8 | 0 | 0 |
| Linux Wayland | SW | Core, initial headless Weston | 393 | 3 | 52 |
| Linux Wayland | SW | Core, focused with keyboard seat | 3 | 0 | 4 |
| Linux Wayland | SW | Core, nested Weston | 393 | 0 | 55 |
| Linux Wayland | SW | Launcher | 61 | 0 | 0 |
| Linux Wayland | SW | Robot | 63 | 0 | 354 |
| Linux Wayland | SW | Resize rerun | 1 | 0 | 1 |
| Linux Wayland | Vulkan | Resize rerun | 1 | 0 | 1 |
| Linux Wayland | GL | Resize rerun | 1 | 0 | 1 |
| Linux Wayland | Vulkan | Core | 392 | 1 | 55 |
| Linux Wayland | Vulkan | DestroyWindowTest, each of three reruns | 1 | 0 | 0 |
| Linux Wayland | Vulkan | Launcher | 61 | 0 | 0 |
| Linux Wayland | Vulkan | Robot | 63 | 0 | 354 |
| Linux Wayland | GL | Core | 393 | 0 | 55 |
| Linux Wayland | GL | Launcher | 61 | 0 | 0 |
| Linux Wayland | GL | Robot | 63 | 0 | 354 |
| Windows x64 | Vulkan | Launcher under concurrent load | 57 | 3 | 1 |
| Windows x64 | Vulkan | Three launcher classes rerun in isolation | 58 | 0 | 1 |
| Windows x64 | SW | Core, focused | 16 | 1 | 4 |
| Windows x64 | D3D11 | Core, focused | 16 | 1 | 4 |
| Windows x64 | Vulkan | Core, focused | 17 | 0 | 4 |
| Windows x64 | GL | Core, focused | 16 | 1 | 4 |
| Windows x64 | SW | Final focused core / launcher / Robot | 3 / 2 / 9 | 0 | 0 |
| Windows x64 | D3D11 | Final focused core / launcher / Robot | 3 / 2 / 9 | 0 | 0 |
| Windows x64 | Vulkan | Final focused core / launcher / Robot | 3 / 2 / 9 | 0 | 0 |
| Windows x64 | GL | Final focused core / launcher / Robot | 3 / 2 / 9 | 0 | 0 |
| Windows x64 | SW, D3D11, Vulkan, GL (each) | Canvas, image paint and rectangles after fix | 8 | 0 | 0 |
| macOS | Metal, GL, SW | Scheduled matrix | — | — | — |

Windows core totals cover 141 test classes and launcher totals cover four.
JarLauncherTest, MainLauncherTest and ModuleLauncherTest each exceeded the
15-second limit once during the concurrent Vulkan run. Their isolated rerun
passed with the same limits. TextFlowCrashTest and ChildStageLocationTest
were run separately to complete Vulkan coverage after the interrupted build.

The final Windows runs used 150% desktop scaling and
`JAVA_TOOL_OPTIONS=-XX:ActiveProcessorCount=4`. They cover QuadraticCssTimeTest,
PangoTest, PlatformExitTest, RectangleTest, ImagePaintTest, TransparentLCDTest,
ImageSmoothingDrawTest and NearAndFarClipTest. Earlier RectangleTest samples intermittently returned
desktop colors on this shared display. A separate Win32 probe verified the
sampled window, logical-to-physical coordinates and solid fills. All four
pipelines passed the unchanged assertions in the final focused runs.
The full keyboard and mouse suite needs a dedicated Windows desktop.

On X11 the first Robot run lacked libxcb-xtest0. After installing it,
the remaining failures involved SwingNodeJDialogTest, ChoiceBox and
ContextMenu dismissal, TextAreaBehaviorRobotTest, DatePicker alerts,
Robot wheel deltas, SceneChangeEventsTest, table header clicks and menu
triggers, TransparentLCDTest, IconifyTest, modal focus and NearAndFarClipTest.
The SwingNode failure came from a WSL session variable setting AWT to
double the scale of the virtual X server. Unsetting GDK_SCALE for Xvfb
made the AWT and FX windows overlap as required.

Openbox can reparent a client while its frame is still at the origin.
In a 120-window reproduction, 11 windows reported (0, 0) even though the
white window was visible at (600, 233). Refreshing coordinates on MapNotify
and ReparentNotify reduced that to zero. This affected background fills
and image positioning tests sampling the black root window. All six
failures in the second full run passed in the 117-case region rerun.
Counts use Gradle JUnit XML, including skipped test classes.

On Wayland the initial Robot run reported 29 failures. AWT-only JFXPanel
tests must run independently of the Glass input gate. Keyboard setup,
tooltip events and cleanup required the injection guard. Nested Weston
resolved the remaining focus failure. A launcher child lost access to its
classes during a concurrent rebuild and timed out. Isolated work trees
fixed this. Interrupted launcher tests now terminate their own child JVMs.

DestroyWindowTest intermittently checked isShowing after the owner had
already closed. It now waits for the dialog to appear, then checks the
owner and closes it in one FX callback.

On Wayland, a renderer can keep the display connected after Glass closes.
Queued events still reference protocol tables during wl_display_disconnect.
WaylandConnectionTest checks that the tables remain live until the last
display lease closes.

MaximizeUndecorated also exposed an asynchronous Wayland error during
teardown. After acknowledging a 1400 by 868 configure, the software
presenter committed a queued 320 by 240 frame. Old frames are now discarded
when their dimensions differ from the configured surface. On SW, Vulkan
and GL, protocol traces and a live maximize probe confirmed the correct
buffer and scene dimensions. Only the global position assertion is skipped.

### Desktop requirements

Run X11 with XTEST, a window manager, consistent AWT and Glass scaling and an
unobstructed display. On Wayland, run Weston nested in Xvfb for a keyboard
seat. A headless Weston instance without a seat cannot deliver the activation
needed by SwingNodeScaleTest and CheckWindowOrderTest.

- MaximizeUndecorated reads the global position of a top-level window.
  Wayland does not publish it. ClipboardTest's two UTF-8 AWT exchange tests
  have no focused Wayland surface or input serial for the selection.
- `RobotCapabilities.Input` requires global input injection.
  `RobotCapabilities.Capture` requires screen readback. Both are unavailable
  to an ordinary Wayland client. On an interactive desktop with a working
  screenshot portal, `-Ppurefx.robot.waylandCapture=true` opts into the
  capture tests, including LinuxScreencastHangCrashTest. The compositor
  may ask for consent. Cursor parking and synthetic cleanup are omitted
  when there is no input injection. The following lists include inherited requirements
  on test bases and individual method requirements.

**Input**

AfterModalClosedTest, BehaviorRobotTestBase,
ChoiceBoxScrollUpOnCollectionChangeTest, ColorPickerTest, ComboBoxTest,
ContextMenuNPETest, DatePickerTest, DatePickerUpdateOnAlertCloseTest,
DialogRepeatedShowHideTest, DialogWithOwnerSizingTest,
DoubleShortcutProcessingTest, DualWindowTest, FocusParentWindowOnChildCloseTest,
KeyEventClosesStageTest, KeyLockedTest, MenuDoubleShortcutTest,
MouseLocationOnScreenTest, RT30650Test, RTLTextCharacterIndexTest,
RTLTextFlowCharacterIndexTest, RobotTest, SceneChangeEventsTest,
SetSceneScalingTest, ShortcutKeyboardTest, SliderTooltipNPETest, StageFocusTest,
SwingNodeBase, SystemMenuBarClickEventsTest, SystemMenuBarEnableTest,
SystemMenuBarHelpMenuTest, TabContextMenuCloseButtonTest, TabPaneDragPolicyTest,
TabPaneReorderTest, TableViewClickOnTroughTest, TableViewContextMenuSortTest,
TableViewResizeColumnToFitContentTest, TextAreaRTLTest, TextCharacterIndexTest,
TextFlowSurrogatePairInsertionIndexTest, TooltipTest, TreeTableViewChangeRootTest,
TreeTableViewResizeColumnToFitContentTest,
WrongStageFocusWithApplicationModalityTest.

**Capture**

AABalanceFlipTest, DrawAfterDeiconifyTest, IconifyTest, ImagePaintTest,
ImageSmoothingDrawTest, JDK8130122Test, JDK8183100Test, MeshCompareTest,
NGNodeDirtyFlagTest, NearAndFarClipTest, PixelBufferDrawTest,
PointLightIlluminationTest, RT30650Test, RT32570Test, RT35019Test, RectangleTest,
RegionUITestBase, RobotTest, SRGBTest, Snapshot3DTest, StageAttributesTest,
StageFocusTest, StageMixedSizeTest, StageRobotTest, SwingNodeBase,
TextAreaRTLTest, TransparentLCDTest, TriangleMeshPNTValidationTest,
TriangleMeshValidationTest, ViewOrderTest.

### Other Robot conditions

| Requirement | Tests or affected cases |
| --- | --- |
| Windows | KeyLockedTest, JFXPanelHiDPITest, JFXPanelScaledTest |
| macOS | JFXPanelTest, DoubleShortcutProcessingTest, SRGBTest, SystemMenuBarClickEventsTest, SystemMenuBarEnableTest, SystemMenuBarHelpMenuTest |
| macOS with Latin layout | ShortcutKeyboardTest |
| Host-specific shortcuts | MenuDoubleShortcutTest |
| Outside macOS | DatePickerTest, RobotTest, SceneChangeEventsTest, SceneChangeShouldNotFocusStageTest, TransparentLCDTest |
| Outside Linux | StageRobotTest, decorated IconifyTest, StageAttributesTest, StageFocusTest |
| Outside Windows | TableViewContextMenuSortTest |
| Outside macOS and Linux | TabPaneDragPolicyTest |
| Outside Wayland | DialogRepeatedShowHideTest, WrongStageFocusWithApplicationModalityTest |
| JDK 24 or newer | SwingNodeJDialogTest, SRGBTest, SwingNodePlatformExitCrashTest on Wayland, LinuxScreencastHangCrashTest on Wayland with screen capture |
| Integral scale | RegionBackgroundFillUITest, RegionBackgroundImageUITest |
| SCENE3D | TransparentLCDTest, AABalanceFlipTest, MeshCompareTest, NearAndFarClipTest, PointLightIlluminationTest, RT35019Test, Snapshot3DTest, TriangleMeshPNTValidationTest, TriangleMeshValidationTest |
| unstable.test | RT30650Test (JDK-8196606), AfterModalClosedTest (JDK-8176776), DualWindowTest (JDK-8321624) |

Upstream exclusions remain in RT23603Test (JDK-8089433), RT32570Test
(JDK-8153542), TextAreaRTLTest (JDK-8189167), RegionBackgroundFillUITest
(JDK-8087813), RegionBackgroundImageUITest (JDK-8088544), MenuDoubleShortcutTest
(JDK-8368074), RobotTest (JDK-8215376) and SystemMenuBarHelpMenuTest
(JDK-8381443). RenderLockCommon has a macOS or Windows requirement.

## Running in CI

Local Linux runs used JDK 25 under WSL with Mesa software drivers, Xvfb,
Openbox and nested Weston. The JVM saw three or four CPUs in the final runs.
No hosted runner or physical macOS verification is included in these results.

The pull request workflow runs the core and launcher suites and two visual
classes, RectangleTest and ImagePaintTest. The scheduled and manually
dispatchable desktop workflow runs all three suites per matrix entry.
Test XML and failure PNGs are uploaded even when a Gradle task fails.
Use `-Ppurefx.system.screenshots=true` only on an isolated desktop. It
captures the screen before teardown when an FX toolkit is available and
the host permits capture. Local runs leave it disabled by default.

## Manual and SWT checks

The opt-in manual apps are separate from check. Monkey Tester includes
keyboard and IME events, clipboard, drag and drop, stage and display pages.
Its four WebView, HTMLEditor, AudioClip and MediaPlayer pages are omitted.

```sh
bash gradlew :purefx-manual-tests:monkeyTester
bash gradlew :purefx-manual-tests:clipboardImage
bash gradlew :purefx-manual-tests:dragAndDrop
bash gradlew :javafx-swt:test -Ppurefx.swt.test=true :purefx-smoke:swtSmoke
```

Windows and Linux X11 passed two SWT tests and the smoke test. SWTCursorsTest
retains the upstream JDK-8367599 exclusion. On GTK, FXCanvas now integrates
Glass dispatch with the SWT thread instead of initializing a second UI thread.
