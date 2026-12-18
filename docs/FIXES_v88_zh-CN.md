# v88 突然断线与重登白屏修复

日期：2026-12-17，Asia/Shanghai。

2026-12-18 源码快照：按用户要求先提交当前修改。食物使用提示“服务器内部错误”仍待修复，本快照不代表食物功能验收完成；仅提交源码、测试、脚本和说明，不发布 JAR 或 Release。

安装目录：`J:\GI\Grasscutter_4_8_0`。启动入口：`start.cmd`。构建入口：`gradlew-jar.bat`，或 `scripts\gradlew-jar.bat`。

## 原因及现场证据

运行中的 v87 JVM 明确报告 `Found 1 deadlock`：游戏定时线程在 `Player.onTick()` 中持有 Player 锁，等待 SatiationManager 锁；处理吃食物请求的逻辑线程持有 SatiationManager 锁，在构造时间通知、调用 `Player.getWorld()` 时等待 Player 锁。两个线程互相等待，游戏更新和登录请求都停止处理，表现为突然掉线、重新进门白屏，KCP 仍能接受连接。

证据：`analysis/jar-build/deadlock-v87-20261217.txt`。该文件来自原运行进程，不是旧日志推测。

恢复过程中还复现了启动时序问题：客户端在资源加载完成前连接，22:43:21 的登录因 `GameData.getConfigGlobalCombat()` 为 null 而失败，22:43:23 资源才加载完成。原代码在 GameServer 构造时就绑定游戏端口，允许尚未完成初始化的服务端处理登录。

## 修改

- SatiationManager 的五个饱食度入口统一使用 Player 锁，与 `Player.onTick()` 保持同一把可重入锁，消除现场锁顺序反转。保留饱食度及惩罚计算逻辑。
- GameServer 将 KCP 初始化与绑定从构造方法移到 `start()`；主启动流程在资源加载完成后才调用该方法。KCP 参数保持原配置。
- 新增 `SatiationConcurrencyTest`，用锁和 latch 强制复现现场线程交错，同时验证增加、自然下降、惩罚下降、移除和满饱食度拒绝。
- `gradlew-jar.bat` 构建 `grasscutter-login48-v88.jar`，版本标识 `v88-local`。`start_config.cmd` 指向该文件，使用 `scripts/java17.cmd` 检测 Java 17。
- `start.cmd` 打印实际 JAR 路径，隔离启动变量，检查配置/Java/JAR，清理后返回 Java 原退出码，并恢复调用目录。

同时同步本机已有的密码账号创建失败处理、好友操作并发保护和列表快照、失效联机请求清理、客户端属性写入限制、分离部署时调度请求关联与重连退出处理，以及代理环境变量/概率解析修正，并附带已有对应回归测试。

本轮修改前的文件保存在本地 `analysis/jar-build/v88-before/`。旧 v87 JAR 保留；没有重置或清空数据库。源码基于远程最新 `main` 整理，保留远程已删除两个旧启动脚本的提交。

## 构建产物

- 文件：`grasscutter-login48-v88.jar`
- 大小：103,041,576 字节
- SHA256：`90397c4389aa6cc0dff5f1446f0e169028bcdf8c92433dae5b8807ab373cbc10`
- `start.cmd -version` 应输出 `2.0.8-v88-local`。

正常启动日志中的 `2.0.3-KeiLuna` 是已有硬编码文本；实际加载文件以 `[ServerArtifact] ...grasscutter-login48-v88.jar` 为准。

## 验证

1. 原饱食度实现运行新增测试时，2 项中 1 项超时；修复后 2 项均通过。
2. 最终源码运行 101 组、11,298 项测试，11,297 通过、1 失败、0 错误、0 跳过。唯一失败为 `FeatureProtocolTest.defaultBannerTableLoadsAndAnswersTheWishEntry`：测试期待默认卡池 893/803，而现有自定义资源使用 `scheduleId=6666`。该单例在原 v87 JAR 上也失败，两个版本卡池资源完全一致，未为通过测试修改卡池。
3. 排除了会真正启动第二份服务端的 `io.grasscutter.GrasscutterTest`。测试使用 Java 17、Gradle 7.4.2 离线缓存；未执行 `clean`，依赖本机已有生成源码与资源。新增饱食度测试不写数据库。
4. JAR ZIP CRC、v87 文件条目保留、本轮编译类与 JAR 一致性检查，以及 `git diff --check` 通过。格式检查限定 SatiationManager 与新增测试，未全量格式化已有改动。
5. 2026-12-17 的 JAR 已通过 `start.cmd` 启动。现场观察：22:53:41 资源加载完成时 UDP 22101 尚未绑定；22:53:43 才完成绑定并启动，未出现启动期登录异常。启动后线程转储未检测到死锁。该检查只证明当时启动及线程状态；用户已确认可进入游戏，随后报告食物使用仍异常。

验证记录位于 `analysis/jar-build/v88-verification/`：`artifact-check.json`、`test-summary.json`、`startup-observation.json`、`threads-final-startup.txt`；最终完整测试 XML 保存在 `startup-fix-test-results/test/`。构建日志见 `v88-startup-build.log`（包含既有卡池失败）及 `v88-startup-final-build.log`（JAR 与格式检查成功）。

## 客户端验收

进门和食物使用需要分别验收。完全退出游戏后重新进入，确认越过白屏并进入场景。吃一次食物，等待至少一分钟，确认角色操作、战斗和饱食度正常，再退出并重新登录。异常时记录操作与时间，以便对应服务端日志。

用户已确认能够进入游戏，随后补充“任何食物、任何角色、任何状态”均提示服务器内部错误，因此食物功能验收尚未完成。2026-12-18 用户要求先上传当前源码。已有日志没有对应的处理器异常；原 `PacketUseItemRsp()` 会将所有使用失败统一回复为 `RET_SVR_ERROR`，具体拒绝路径仍需通过实际请求确认。

2026-12-17 曾在当时 JVM 中临时注册食物请求/响应诊断监听；代码和记录仅保存在本地忽略的 `analysis/jar-build/` 中，未纳入仓库。监听不修改物品或角色状态、不写入启动配置，关闭/重启服务后不会自动安装。

## 构建复现

在安装目录的 PowerShell 中执行：

```powershell
$env:GC_NO_PAUSE = '1'
.\gradlew-jar.bat spotlessCheck -I scripts\v88-checks.gradle --offline -PskipHandbook --console=plain
```

执行测试可在任务参数中追加 `test`；上述既有卡池断言将导致测试任务返回失败，需结合明细判断，不能将其标记为全套通过。避免在服务端运行时覆盖正在加载的 JAR；先输出其他文件名，停止旧进程后再替换。
