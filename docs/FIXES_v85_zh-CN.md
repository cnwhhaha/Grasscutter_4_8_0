# v85 联机协议修复及好友申请诊断

本机目录：`J:\GI\Grasscutter_4_8_0`。JAR：`grasscutter-login48-v85.jar`，版本 `2.0.8-237a303-v85-local`。启动脚本已指向 v85。保留 v82–v84 修改，尚未提交或上传仓库。

## 本次修复

- 联机玩家 Lv60 显示为 Lv1，人数显示 60/4：纠正 `OnlinePlayerInfo` 的字段语义。4.8 原生 tag 3 是玩家等级，tag 6 是世界当前人数。Lv60、单人世界现在输出等级 60、人数 1。
- 申请加入世界后房主收不到：补全 4.8 的申请请求、申请回包、房主答复请求、答复回包和申请结果通知，共五条消息。已有房主通知及业务处理逻辑继续使用；覆盖申请、重复申请、同意、拒绝和无效目标。
- `run-login48.cmd`、`run-java17.cmd`、`start_config.cmd` 和构建入口改用 v85。

证据：`protocol/4.8/social-v85-native-evidence.json`。字段和消息身份来自指纹匹配的 4.8 ARM64 发送器、读取器、消费者和联机界面；地址仅适用于该 ARM64 构建。未修改生成的 Java 协议源码。历史 v83 证据中 `OnlinePlayerInfo` tag 3/6 的解释由本次证据替代。

## 登录验证

保留 v84 的网格哈希修复，以及在世界集合锁外执行 tick 的修复。用户于 2026-12-13（Asia/Shanghai）确认：重启后第一次点门已经正常进入。本次不把独立网格构建耗时当作客户端登录耗时。

## 好友申请：仍在定位

用户确认 v83/v84 两个账号同时在线仍收不到申请。本次没有据此宣称好友申请已修好，也没有猜测修改已核对的原生字段。

重新核对了添加好友请求、回包、通知、资料序列化及接收器。新增自动测试通过生产处理器发现、原始 4.8 请求、真实 `Friendship.toProto` 和 `PlayerProfile.getPlayer`，以及真实 `GameSession` 收发封包直至写入模拟 KCP 通道，验证通知和成功回包的编号、UID 与内容。测试替换数据库读写及最终网络通道，不能代替两台实际客户端验证。

现有现场日志不足以判断点击请求是否到达处理器。v85 增加 `[Social48]` 日志，记录社交消息名称、CMDID、UID、会话状态、目标是否在线、待处理关系、结果数字及投递状态；不记录名字、签名、认证内容或完整消息体。

- `RECV ... AskAddFriendReq ... handler=HandlerAskAddFriendReq`：服务端收到点击请求。
- `FRIEND ... exists=true online=true ...`：解析的目标存在且在线。
- `SEND ... AskAddFriendNotify ... status=queued`：通知已交给接收方传输通道，仍不等于客户端已经显示。
- `SEND ... AskAddFriendRsp ...`：本次申请结果；tag 9 省略代表默认成功 0，非零时日志显示其值。
- `CANCEL`、`status=cancelled` 或 `status=failed`：事件取消或发送失败。
- `GetPlayerAskFriendListRsp` 的 `playerCount/playerUids`：申请查询实际返回的记录。

## 本机验证

15 个测试套件共 9,890 项通过，失败、错误、跳过均为 0。包括 9,748 个兼容向量；其中四个 `OnlinePlayerInfo` 标量向量仅纠正原生 tag，保留原值。v85 新增六项测试，覆盖真实资料和传输封包，以及完整联机申请与答复。仍回归登录、好友聊天、资料、副本、热更新、实体控制器、网格与世界锁、树脚本。

Java 17 编译。最终打包报告 `validation.json` 列出 JAR SHA-256、CRC、编译输出/运行时资源一致性、三个启动入口从含空格目录执行 `-version` 的结果及补丁检查。没有自行启动、停止或重启用户的服务端。

## 本次需要的游戏内复现

在旧服务端控制台执行 `stop`，等待退出后运行 `run-login48.cmd`。启动日志 `[ServerArtifact]` 应指向 `grasscutter-login48-v85.jar`。两个客户端重新登录。

1. A、B 均在线，A 搜索 B 的 UID 并点击添加好友；B 查看申请页。若仍收不到，回复点击完成及两个 UID，保留 `logs/latest.log`，便于对照 `[Social48]` 的请求、目标解析、投递与申请查询。
2. 检查联机界面 Lv60 玩家显示 60 级，单人世界人数显示 1/4。A 申请加入 B 的世界，B 分别测试拒绝和同意，检查双方反馈及进入场景。
3. 回归好友首次打开列表和展示角色详情。保留 v82 外部树脚本。

好友现场定位和 v85 联机客户端验证仍待完成；用户验收通过后再提交、上传仓库。

## 复现构建

```powershell
$env:GC_NO_PAUSE = '1'
$env:GRADLE_OPTS = '-Xmx128m'
& 'J:\GI\Grasscutter_4_8_0\scripts\gradlew-jar.bat' --offline -PskipHandbook -PbuildGitHash=237a303-v85-local --no-daemon --max-workers=1 '-Dorg.gradle.jvmargs=-Xmx768m -Dfile.encoding=UTF-8'
```

协议生成：`python -X utf8 scripts/proto48/runtime.py`。完整测试命令保存在交付包 `verification/v85-regression-command.ps1`；构建日志保存在 `verification/v85-regression.log`。
