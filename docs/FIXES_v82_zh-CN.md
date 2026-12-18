# v82 本地验证说明

本轮根据现有服务端日志修复已确认的问题。基线提交为 `237a303`，本地构建标识为 `2.0.8-237a303-v82-local`。等待客户端验证后再提交、上传仓库。

## 修复内容

- `resources/Scripts/Gadget/tree.lua` 的受击回调定义 `count`，却用未定义的 `length` 判断果实数量，导致 `attempt to compare nil with number`。改为使用 `count`，覆盖无果实、单个果实和多个果实的测试。
- 启动和构建脚本共用 `scripts/java17.cmd`，支持 `GC_JAVA_EXE`、`JAVA_HOME`、PATH 以及常见 Java 17 安装目录，并检查主版本，避免使用本机默认的 Java 25。
- `run-login48.cmd`、`run-java17.cmd` 和 `start_config.cmd` 指向 `grasscutter-login48-v82.jar`。
- 两个构建入口均从自身路径定位项目目录，传递 Gradle 参数并保留失败退出码。设置 `GC_NO_PAUSE=1` 可关闭交互暂停。
- Git 只额外纳入修复后的 `tree.lua`，其他外部资源继续忽略，便于后续同步这项资源修复。

树脚本属于外部资源，运行时从 `resources/Scripts/Gadget/tree.lua` 读取。分发时需要同时携带该文件和启动脚本；单独替换 JAR 不包含这项 Lua 修复。

## 验证

- 用原始脚本重现了相同的 Lua nil/number 异常，修复后相同回调通过。
- 65 项定向测试全部通过，无失败、错误或跳过：树脚本 3 项、实体控制器上下文 10 项、热更新配置 17 项、副本兼容 14 项、登录消息 7 项、活动副本入口 10 项、登录握手 4 项。
- 校验 JAR 的 ZIP CRC、Java 17 字节码及其与本次编译文件的一致性；与 v81 比较，所有资源和业务类保持一致，仅 3 个包含版本常量的类发生变化。
- 从项目外目录、含空格的安装路径运行三个启动入口的 `-version`，均打印本轮构建标识并返回 0；显式指定 Java 25 或不存在的 Java 路径返回 1。`JAVA_HOME` 指向 Java 25 时可自动找到 Java 17。
- 格式化范围仅为新增测试文件；定向测试不启动完整服务端。未执行客户端游戏内验证。

## 本机验证

本机服务端目录：`J:\GI\Grasscutter_4_8_0`。旧的 v81 进程保持运行。

1. 在旧服务端控制台输入 `stop`，等待关闭。
2. 运行该目录下的 `run-login48.cmd`，确认日志中的 `[ServerArtifact]` 指向 v82 JAR。
3. 登录客户端，攻击挂有苹果的树检查落果，并攻击没有果实的树；观察服务端是否还出现 `OnBeHurt` 的 nil/number 异常。
4. 复测登录与常用传送功能，并反馈其他需要修复的问题的触发操作与实际表现。

如果只需检查构建版本，可运行：

```bat
run-login48.cmd -version
```

## 本轮构建命令

使用 Gradle 7.4.2、Java 17，从项目外目录调用构建入口，使用缓存依赖并跳过手册生成：

```powershell
$env:GC_NO_PAUSE = '1'
$env:GRADLE_OPTS = '-Xmx128m'
& 'J:\GI\Grasscutter_4_8_0\scripts\gradlew-jar.bat' --offline spotlessApply test --tests emu.grasscutter.scripts.TreeControllerTest --tests emu.grasscutter.scripts.EntityControllerContextV74Test --tests io.grasscutter.protocol48.DailyDungeonCompatibilityTest --tests io.grasscutter.protocol48.RechargeEntryProtocolTest --tests emu.grasscutter.server.http.dispatch.Hotfix48ConfigTest --tests io.grasscutter.protocol48.LoginMessagesTest --tests io.grasscutter.protocol48.TokenHandshakeTest -PskipHandbook -PbuildGitHash=237a303-v82-local --no-daemon --max-workers=1 '-Dorg.gradle.jvmargs=-Xmx768m -Dfile.encoding=UTF-8' -I '<工作目录>\v82-format.gradle'
```

`v82-format.gradle` 只将本次格式检查限定到新增测试：

```groovy
allprojects {
    afterEvaluate {
        if (plugins.hasPlugin('com.diffplug.spotless')) spotless.java {
            target 'src/test/java/emu/grasscutter/scripts/TreeControllerTest.java'
        }
    }
}
```
