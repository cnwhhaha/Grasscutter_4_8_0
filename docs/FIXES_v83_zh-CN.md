# v83 好友、角色展示和联机修复

本机目录：`J:\GI\Grasscutter_4_8_0`。JAR：`grasscutter-login48-v83.jar`，版本标识 `2.0.8-237a303-v83-local`。保留 v82 的树脚本和 Java 17 启动修复。修改尚未提交或上传，等待游戏内验证。

## 修复内容

- 好友搜索后添加无反应：补齐 4.8 添加请求、回包和通知的协议映射；在线接收方即使未打开好友页也加载好友记录并收到通知。无效目标、重复申请和已经是好友均返回结果。
- 首次打开好友界面为空：补齐好友列表及申请列表的请求映射，处理请求前加载记录，并返回好友和收到的申请。登录加载仅通知收到的申请，不再把自己发出的申请当成收到的申请。
- 接受或拒绝申请：使用申请者 UID 清除待处理记录，更新双方关系并刷新好友列表；防止自己处理发出的申请。
- 别人无法查看展示角色详情：补齐角色详情请求映射，启用展示时返回详情，关闭时返回空列表；目标不存在也回复错误。读取离线角色时复用已加载玩家，跳过失效的展示角色 ID。
- 联机 UID 搜索无反应：新增 UID 搜索处理器，在线返回玩家信息，离线或无效身份返回明确结果。
- 联机世界列表为空：补齐联机列表请求映射，返回其他在线玩家的房主世界，排除自己、访客和断开会话的玩家；补充玩家世界等级，供客户端正确分组显示。
- `run-login48.cmd`、`run-java17.cmd`、`start_config.cmd` 和构建脚本指向 v83。

原生映射证据保存在 `protocol/4.8/social-v83-native-evidence.json`。消息编号和字段来自归档的 4.8 原始描述及匹配指纹的 ARM64 UI/发送器/接收器。未修改生成的 Java 协议源码。角色展示设置回包原有字段映射已正确，本轮没有调整该回包字段。

## 已执行的验证

- 12 个测试套件共 9,880 项通过，失败、错误、跳过均为 0。其中 9,748 项为已有协议字段兼容向量，132 项为功能测试。
- 新增 14 项社交测试，通过真实包分发器输入原始 4.8 请求，再用独立原始描述解码回包；覆盖申请、重复和无效目标、接受/拒绝、首次加载、离线申请登录通知、展示开关与隐私、UID 搜索、世界列表及访客过滤。
- 社交测试用内存记录替代数据库读写，并检查双向关系、保存调用和展示设置序列化；未连接或修改用户的实际数据库。
- 回归好友聊天、资料、联机流程、登录握手、副本、热更新、实体控制器和树脚本。
- Java 17 编译；JAR CRC、编译输出及资源一致性已校验。三个启动入口从项目外目录和含空格的路径运行 `-version` 均通过。
- 未运行完整服务端或进行游戏内双账号验证，以下步骤仍需用户确认。

## 游戏内验证步骤

如果旧服务端仍在运行，先在其控制台输入 `stop` 并等待退出，再运行本机目录中的 `run-login48.cmd`。确认 `[ServerArtifact]` 指向 v83 JAR；两个客户端都重新登录，避免旧页面缓存。

1. 用两个账号 A、B 登录。A 在好友界面搜索 B 的 UID 并添加，确认 A 收到结果且 B 收到申请；B 接受后检查双方好友列表，再关闭好友页重新打开，确认无需切换页签即可显示。
2. 用未成为好友的两个账号测试拒绝申请和重复添加；接收方离线时发送申请，再登录接收方检查申请。
3. B 选择展示角色并开启“显示角色详情”，A 打开 B 的资料和角色详情，检查等级、武器、圣遗物等；关闭 B 的展示设置后，A 重新打开资料检查权限。B 重新登录后复查设置是否保留。
4. 两人各自在自己的世界中，并允许联机。A 打开多人联机界面，确认 B 的世界出现；搜索 B 的 UID 检查信息，再让 B 下线，检查刷新和搜索结果。验证时注意客户端本身的世界等级和联机限制。
5. 回归登录、常用传送、攻击果树。v82 的 `tree.lua` 是外部资源，需随 JAR 一并保留。

本机已放好新 JAR 和启动脚本。交付压缩包用于备份或复制到其他同版本安装；其中不含完整游戏资源或数据库。验证通过后再提交和上传仓库。

## 复现构建

```powershell
$env:GC_NO_PAUSE = '1'
$env:GRADLE_OPTS = '-Xmx128m'
& 'J:\GI\Grasscutter_4_8_0\scripts\gradlew-jar.bat' --offline test --tests io.grasscutter.protocol48.SocialProtocolV83Test --tests io.grasscutter.protocol48.FriendChatProtocolTest --tests io.grasscutter.protocol48.ProfileProtocolTest --tests io.grasscutter.protocol48.MatchmakingProtocolTest --tests io.grasscutter.protocol48.AllBridgeFieldsV78Test --tests emu.grasscutter.scripts.TreeControllerTest --tests emu.grasscutter.scripts.EntityControllerContextV74Test --tests io.grasscutter.protocol48.DailyDungeonCompatibilityTest --tests io.grasscutter.protocol48.RechargeEntryProtocolTest --tests emu.grasscutter.server.http.dispatch.Hotfix48ConfigTest --tests io.grasscutter.protocol48.LoginMessagesTest --tests io.grasscutter.protocol48.TokenHandshakeTest -PskipHandbook -PbuildGitHash=237a303-v83-local --no-daemon --max-workers=1 '-Dorg.gradle.jvmargs=-Xmx768m -Dfile.encoding=UTF-8'
```

`gradlew-jar.bat` 会同时执行 `jar` 任务，输出到项目根目录。协议映射生成命令：`python -X utf8 scripts/proto48/runtime.py`。
