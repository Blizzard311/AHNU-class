# AHNU-class 测试说明

## 0.6.6 回归

结果见[本次验收记录](../QA-STATUS.md)。使用 JDK 17 或 21、Android SDK 35、Build Tools 34.0.0、Python 3、Node.js 和 Playwright Chromium。在项目根目录运行以下命令。若使用已有的 Chromium，可将 `CHROME_BIN` 设为其可执行文件路径。

```bash
./gradlew :app:assembleDebug :app:assembleRelease :app:testDebugUnitTest :app:testReleaseUnitTest :app:lintDebug :app:lintRelease
bash tests/check.sh
```

离线更新测试以本地 APK 和 Android 的 org.json 实现作为输入，不访问更新服务器。可使用 Maven Central 的 [android-json](https://repo.maven.apache.org/maven2/com/vaadin/external/google/android-json/0.0.20131108.vaadin1/android-json-0.0.20131108.vaadin1.jar)，SHA-256 为 `dfb7bae2f404cfe0b72b4d23944698cb716b7665171812a0a4d0f5926c0fac79`。把 `ANDROID_JSON_JAR` 设为文件路径后，`tests/check.sh` 会一并运行更新测试。也可单独运行以下命令。

```bash
python3 tests/check_updater_offline.py "$ANDROID_JSON_JAR" app/build/outputs/apk/debug/app-debug.apk
```

`CalendarLayoutTest` 会用 Robolectric 的原生绘制模式测量首页和写入日历页。标准字号使用 360dp 宽的日间布局。145% 和 200% 字号使用 320dp 宽的夜间布局，检查星期栏日期间距、按钮宽度、提醒时间和闹钟入口。

### 新版模拟器测试

以下命令仅用于空白、断网、随时可以销毁的 Android SDK 模拟器。运行前请用 `adb devices` 确认 `ANDROID_SERIAL` 指向该模拟器。探针使用调试签名，只针对独立的 `.dev` 包，操作合成的日历、偏好和通知。

```bash
bash tests/build_probes.sh
adb install -r -g app/build/outputs/apk/debug/app-debug.apk
adb install -r build/probes/probes.apk
adb shell am instrument -w ahnu.timetable.probes/ahnu.timetable.ClockLayoutProbe
adb shell am instrument -w ahnu.timetable.probes/ahnu.timetable.ManualProbe
adb shell am instrument -w ahnu.timetable.probes/ahnu.timetable.ManualFlowProbe
adb shell am instrument -w ahnu.timetable.probes/ahnu.timetable.ManualNoticeProbe
adb shell am instrument -w ahnu.timetable.probes/ahnu.timetable.CalendarProbe
adb shell am instrument -w ahnu.timetable.probes/ahnu.timetable.UpdateProbe
```

`ClockLayoutProbe` 需要空白本机课表。用临时合成课表检查标题、快捷入口、滚动到底时的最后一项、固定底栏、写入日历的课次数和导出按钮、闹钟入口和返回操作。可在标准字号及小屏大字号下分别运行。使用 `adb exec-out run-as io.github.blizzard311.kexu.mobile.dev cat cache/layout-home.png > home.png` 获取界面截图。另有 `layout-bottom.png`、`layout-write.png`、`layout-times.png`、`layout-clock.png` 和 `layout-modes.png`。Android 10 及以上还会核对选时间、选通知方式、设置近期和远期闹钟的弹窗，分别保存 `layout-picker.png`、`layout-notify.png`、`layout-confirm.png` 和 `layout-far.png`。

`ManualProbe` 检查四类手动日程和通知类别。在 Android 10 及以上，`ManualFlowProbe` 从首页点「添加提醒」，填写模拟期中考试，勾选「保存后添加到手机日历」，再从详情重复写入。它会读回系统日历，对照事件编号、地点和备注，最后清理自己的记录。`UpdateProbe` 检查 221 条日历记录的变动。

`ManualNoticeProbe` 需要空白本机课表、通知及精确闹钟权限。将应用放到后台，分别为静音、仅振动、仅响铃和响铃并振动创建一条测试考试，等待系统实际投递。检查通知文本、类别、声音和振动选项以及课程类别是否保持不变。完成后自动删除测试事件，手动提醒方式设为响铃并振动。

在 AOSP Android 13 上，可用 `adb shell dumpsys notification` 核对 `mDisableNotificationEffects` 和 `mZenMode`。即使系统返回的通知类别设置正确，全局提示效果关闭时也可能只显示横幅。将提示效果和通知音量调整至正常，再用 `adb logcat -b events -d -s notification_alert` 核对实际振动、响铃标志。测试探针不会改动系统的音量或勿扰模式。

检查系统时钟时，模拟器需安装 AOSP 时钟并允许它发送通知，预先没有已开启的其他闹钟。先用 `ClockFallbackProbe` 模拟拒绝创建闹钟和显示闹钟列表的调用。探针检查是否仍能从应用入口打开真实时钟，并确认没有新建闹钟。最后运行 `SystemClockProbe`，通过「前往时钟」建立一个真实的一次性闹钟，输出目标时间，核对闹钟的归属和时间。

```bash
adb shell am instrument -w ahnu.timetable.probes/ahnu.timetable.ClockFallbackProbe
adb shell am instrument -w -e soon true ahnu.timetable.probes/ahnu.timetable.SystemClockProbe
```

带 `-e soon true` 时闹钟将在一到两分钟内触发。探针通过后，可强行停止模拟器上的 `.dev` 测试应用并熄屏。到点查看系统时钟界面，用 `adb shell dumpsys audio` 核对 `USAGE_ALARM` 播放器的 UID 是否属于 `com.android.deskclock`。在时钟里关闭本次测试闹钟。

### 在系统安装器中复测更新

仅在隔离、断网的 Android 13 AOSP 模拟器中运行。下列脚本使用相同的调试签名，生成 `0.6.5` 和 `0.6.6` 测试包。默认用当前源码模拟旧版。若需验证真实的旧版代码，先把环境变量 `AHNU_LAB_OLD_SRC` 指向旧版的 `app/src` 目录，例如提交 `df39a81` 的独立工作树。测试包名以 `.lab` 结尾，与正式包和 `.dev` 分离。探针在自己的进程内模拟 GitHub HTTPS 响应，Android 仍会实际检查并安装新版 APK。

```bash
bash tests/build_probes.sh --update-lab
adb install build/probes/update-old.apk
adb install build/probes/update-lab.apk
probe=ahnu.timetable.updatelab/ahnu.timetable.UpdateFlowProbe
adb shell am instrument -w -e phase download "$probe"
```

首次运行时不要授予该测试包安装权限。探针会点「下载」和「稍后」，验证匿名更新提示、缓存、签名与只读文件访问。接着在模拟器设置中允许测试包安装应用，再执行以下命令。

```bash
adb shell am instrument -w -e phase install "$probe"
```

在系统安装器的提示中确认更新，等待系统报告安装成功，点「完成」退出安装器。关闭测试包的安装权限，再验证版本、本机课表、勾选范围、手动考试、课前提醒、系统时钟偏好、两类通知方式及缓存清理。

```bash
adb shell am instrument -w -e phase verify "$probe"
```

## 0.6.0 历史记录

2026 年 12 月 13 日。JDK 21 与 Android SDK 35 命令行工具构建，最低 API 28，目标 API 35。应用 ID 为 `io.github.blizzard311.kexu.mobile`，versionCode 为 8。

- 安装包 SHA-256 为 `1a8c61cd95fa7848c1e7af2efa98d04b79fdcb81184d07ad9e697ac1ffe58ea6`。
- APK 签名证书 SHA-256 为 `775d9470f0e06fc197ea0516764bd5d0d04e7cdb28bd6ccadde62a066ad75810`。0.5.0、0.5.1、0.6.0 的应用 ID 与签名证书均相同。只在独立模拟器上安装测试。

### 0.6.0 当时的验证

使用断网的 Android 13 SDK 模拟器和示例数据。测试从未使用学校账号。退出进程测试采用强制停止再手动重开，后台触发测试采用将任务移至后台。这两种测试覆盖的行为不同。

| 范围 | 验证结果 |
| --- | --- |
| 离线课表 | 在 0.5.1 保存 69 次示例课的本机副本，去掉一门 17 次的课和另外一次，升级到 0.6.0 时拒绝日历权限。首页显示 69 次，导出仍是 3/4 门、51 次。0.6.0 全新读取也重复验证了这个流程 |
| 查看所有课程 | 示例物流课的 18 次课可从已结课列表打开。总课时 85、已排 78 的重修免听课只供查阅。免听和网课不会触发课前提醒或起床闹钟 |
| 单次修改和期末考试 | 模拟点击大学英语，修改教室并增加备注。下周原教室保持不变。添加一场 09:00–11:00 的考试，与英语课重叠时确认保留，首页标出冲突。强行停止再重开，考试、教室、提前量和初始课表都还在 |
| 提醒 | 无日历权限时，模拟器实际收到通过 AlarmManager 调度的独立提醒。五秒试听可启动并停止媒体播放。以明天 09:00 第一场考试、下午 14:00 第一堂课为例，提前 45 和 30 分钟分别得到 08:15、13:30 |
| 后台闹钟 | 用按当前时间生成的测试课次，不改系统时钟。核对系统已排闹钟，将 AHNU-class 切到后台，等待系统触发，验证前台服务和播放器启动、通知按钮可停止、下次闹钟续排、关闭后取消。模拟器无音频输出，未听测铃声 |
| 日期和排序 | 模拟覆盖固定时刻、相对提前、同一半天多堂课、晚上、免听课、手动补课、期中考、期末考、非课程事项、重复时间、已过期提醒和节次覆盖。虚拟时钟在上海、东京和洛杉矶三个系统时区各回放 5 条前台时间线 |
| 日历读写 | 模拟器验证取消写入、跨冬夏令时首周重排、无效页面保留原课表、重复导入、教室变化更新、调课后定位旧日程。用合成页面复测新版姓名、免听标记、18 次示例物流课和 69 次总排课 |
| 批量日历操作 | 对 221 个测试事件做 29 项检查，涵盖部分更新、拒绝过期确认、删除单条、补回缺失事件、只改未来提醒及清理 |
| 权限全部关闭 | 在无教务数据、无日历、无通知、无精确闹钟权限时，添加的独立补课可见并能删除。提醒页标注缺少的权限并显示暂不响铃，系统中没有对应起床闹钟 |
| 单次换教室与 ICS | 通过应用实际导出路径写入 24 条日程的私有测试文件。四次同一课程中保留三次原教室，一次为新教室。个人备注没有进入文件。复测按周翻页、日历单次移除及取消 |
| 页面与导出 | 离线 Chromium 的页面读取 41 项、示例物流课导入 64 项、组合课表到 ICS 的衔接 131 项均通过 |


## 本机复测

在 AHNU-class 工程根目录运行以下 PowerShell 命令。9 组普通 Java 测试合计 918 项断言，包括逐课次和逐时刻检查。需 JDK 17 或 21 及 Python 3。

```powershell
$src = "app/src/main/java/ahnu/timetable"
New-Item -ItemType Directory -Force build/check | Out-Null
javac -encoding UTF-8 -d build/check "$src/AhnuCourseParser.java" "$src/Schedule.java" "$src/CourseCalendar.java" "$src/Portal.java" "$src/BellSchedule.java" "$src/Agenda.java" "$src/LocalTimetable.java" "$src/Planner.java" tests/PlannerTest.java tests/LocalCopyTest.java tests/ParserTest.java tests/BatchTest.java tests/PortalTest.java tests/SeasonTest.java tests/AgendaTest.java tests/ImportTest.java tests/OfflineFlowTest.java tests/RebaseEditsTest.java
java -cp build/check ParserTest
java -cp build/check BatchTest
java -cp build/check PortalTest
java -cp build/check SeasonTest
java -cp build/check AgendaTest
java -cp build/check ImportTest
java -cp build/check LocalCopyTest
java -cp build/check PlannerTest
java -cp build/check ahnu.timetable.RebaseEditsTest
python tests/replay_clock.py
```

网页测试需要 Python、Playwright 和 Chromium。在同一目录中继续执行以下命令。脚本使用本地拦截的页面和本地的 `courses.html`、`logistics.html`，不需要学校账号。如使用已有的 Chromium，可将环境变量 CHROME_BIN 设为其可执行文件路径。

```powershell
python -m pip install playwright
python -m playwright install chromium
$env:AHNU_TEST_CLASSES = "build/check"
python tests/collect_test.py
```

## 模拟器测试入口

`emulator` 目录的 Instrumentation 类不包含在安装包中。它们会操作测试应用的网页状态、偏好设置和测试日历，限独立、空白、断网的 SDK 模拟器。构建独立测试 APK 时指定相应 Instrumentation 类、被测包名，并使用与被测 APK 一致的签名。源码没有附带配套安装包的签名私钥。自行编译的开发版目标包名带有 `.dev` 后缀。

- PlannerProbe 使用 2026 年 12 月 13 日作为今天，模拟次日考试和更换教室。先运行 ImportProbe 的 seed 阶段，拒绝日历权限，授予通知及闹钟权限。强制停止应用后依次运行 PlannerProbe 的 `-e phase seed` 和 `-e phase resume`，中间再次强制停止。后者等待通知实际出现。
- AccessProbe 使用无本机数据、无通知、无日历、无精确闹钟权限的测试应用，检查手动添加、关闭和未授权提示。
- WakeProbe 需要空白应用数据、通知及精确闹钟权限。在当天临时设定第 1–2 节的上课时间，将闹钟安排在约一分钟后。结束时检查下一次和关闭行为。请避免在临近午夜时运行。
- ImportProbe 使用 2026 年 12 月 13 日的预览状态和 2026–2027 学年第一学期的测试课表。需空白日历、系统 API 29 以上、已授予日历权限。加入 `-e suffix Dark` 只改变文件名，实际夜间模式由模拟器切换。测试新旧版混合标记需用 0.6.0 的正式包名。
- 重启测试使用 ImportProbe 的 `-e phase seed`、`-e phase resume`、`-e phase save`、`-e phase archive` 四个阶段。每阶段间强制停止应用。前两阶段撤销读写日历权限，后两阶段授予权限。只在空白的 SDK 模拟器中运行。
- SessionProbe 与 PortalProbe 验证网页登录入口及异常路径。
- SeasonProbe 在撤销日历权限后加 `-e deny true` 验证拒绝授权。授予日历权限后不传参数，验证预览、确认、作息切换和调课。
- WeekProbe、CalendarProbe、UpdateProbe 需要读写日历权限。分别验证周视图及导出、去重及清理、批量提醒及日历变动。
- UpgradeProbe 仅保留作 0.3.0 → 0.4.0 历史回归参考，不适用于 0.6.0。在 0.3.0 启动时加 `-e seed true` 写入合成课次。以相同签名更新应用后不传参数，检查保留情况。
- ClockProbe 在前台等待实际时间经过，默认检查 45 分钟课和 5 分钟课间，可用 `-e short true` 检查 5 分钟、5 分钟课间及下一次 5 分钟课全部结束。测试不会更改系统时钟。

## Galaxy S25 Ultra 使用前建议验证

1. 不授予日历权限，导入后划掉最近任务并重开。核对课名、日期、地点和学期。先前只有 0.5.0 内存中的课表需重新导入。
2. 允许 AHNU-class 发送通知，添加一条三分钟后开始的「其他提醒」，选「开始时」。锁屏，检查通知时间及点开后的日期。完成后删除测试事项。
3. 首次开启起床闹钟时按提示允许「闹钟和提醒」，先用试听按钮确认音量。选择没有其他课程的上午或下午，加一条十分钟后开始的补课，闹钟选自定义提前五分钟。检查界面的下次时间是否正确。锁屏等待，响铃后点通知停止。最后删掉测试事项并恢复自己的设置。晚间课程和「其他提醒」不会触发起床闹钟。
4. 若同时写入手机日历，留意日历提醒和 AHNU-class 通知是否重复。已经使用日历提醒时可以关闭 AHNU-class 的统一课前提醒，起床闹钟仍能单独开启。

## 真机仍需核对

未在 Galaxy S25 Ultra、Android 16 或三星日历上执行。锁屏和省电环境下的真实响铃、系统重启后的提醒恢复、第三方日历导入 ICS、系统文件选择器保存和校方网页实际登录需要在对应环境验证。没有使用 Android Studio 图形界面运行 Gradle 构建。

复测教务登录时，点「教务登录」，看到学生首页后点左上角关闭，再立即点同一个入口。若再次出现表单，请注意是否曾经先显示首页、是否有页面提示。无需提供密码、验证码、Cookie 或带身份信息的截图。

## 同学期刷新与 ICS 恢复回归

`RefreshAndIcsTest` 检查同课程编号少读一周、连堂缩短、只换教室、课次延长、切换学期，以及用新实例取回暂存 ICS、取消清理和失效草稿清理。运行上面的 JVM 编译命令时追加 `"$src/PendingIcs.java" tests/RefreshAndIcsTest.java`，随后运行 `java -cp build/check ahnu.timetable.RefreshAndIcsTest`。

Android 端验收：同一首周导入合成的两周课表，再读取仅剩一周的同编号课表。取消后保留两周和原提醒；明确替换后只保留读到的课次，不写手机日历。另打开 ICS 保存选择器，退到后台让 Android 回收应用进程（不要强行停止），选择保存并核对文件中的课次。取消时不应生成导出文件。JVM 用例不代替系统选择器端到端验收。

## 提醒通知设置、重新读取及手动日历备注

在上述 JVM 编译命令增加 `"$src/ExportSelection.java" tests/ExportSelectionTest.java` 后运行 `java -cp build/check ahnu.timetable.ExportSelectionTest`。真机验收：仅关闭手动提醒的通知类别，添加一条未来考试，提醒页应有相应提示；点「去开启」应进入该类别，课程通知不受影响。另在临时日历写入带备注的手动事件，验证备注可见；编辑备注后再次写入应更新原条目，不新增重复事件。不要用正式日历做测试。

## 更正首周后的重复课次及延迟提醒

在 JVM 编译命令添加 `"$src/CalendarCollisionIndex.java" tests/CalendarCollisionTest.java`，运行 `java -cp build/check ahnu.timetable.CalendarCollisionTest`。该用例复现更正首周后同课程、同日期、同节次具有不同的历史标记，另覆盖同学期更新、异日课和手动事件不误拦。PlannerTest 检查开始前的迟到提醒仍可送达、开始后过期的提醒不补发、起床闹钟的原限制不变。

系统验收：先用合成课表写入测试日历，再更正首周并尝试同步重叠课次。应提示旧记录且整批不写入；核对旧记录仍在，且未影响手动日程或其他日历。迟到提醒需在独立测试机验证系统实际投递。
