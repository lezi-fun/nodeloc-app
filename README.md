# NodeLoc 社区版 Android 客户端

这是面向 [NodeLoc 社区](https://www.nodeloc.com) 的第三方开源客户端。内容版权归社区及各原作者所有。正式构建见 [Releases](https://github.com/lezi-fun/nodeloc-app/releases)，这个开发分支尚未正式发布。

## 2.0 接口迁移

当前适配基于 [官方 Android 2.0.7 的 e1d75f2](https://github.com/nodeloc/nodeloc-android/tree/e1d75f27127156f901cbaa813d574ac91b702ed5)。应用保留包名 `app.nodeloc`，通过 `https://www.nodeloc.com/api/v1/` 访问站点。升级后请重新登录，旧版 Discourse Cookie 无法用于新会话。

- 首页提供推荐、最新、新鲜、热门、上升、精选。登录后可浏览已加入的节点和收藏。各栏分别保存滚动位置和分页进度，点击当前栏目回到顶部。
- 最新和新鲜栏目会在前台提示新话题，点击提示后才刷新。侧栏可按节点或标签浏览。设置里可以切换紧凑模式或关闭缩略图。
- 话题支持树状回复、排序、原文与译文切换、关注话题、顶踩、收藏、投票及抽奖参与。发帖按节点规则显示可选标签。高级搜索筛选当前返回的话题。
- 账号支持密码、验证码、两步验证和浏览器 PKCE 授权。应用使用 Android Keystore 保护会话令牌。浏览器回调使用 `nodeloc://auth`，同时安装多个客户端时请选择发起登录的应用。
- 支持关注、私信、群组与频道聊天。前台通过事件流更新消息和未读数，后台使用 Android 定期任务检查通知。

此分支聚焦社区阅读和交流。未接入官方设备认证、专属奖励、短视频推荐页和推荐行为上报。旧版里依赖 Discourse 插件的打赏、Wiki 和部分管理操作暂不提供。在线 GIF 搜索依赖构建时的 `KLIPY_API_KEY`，未配置时可直接选择本地 GIF。

## 构建与测试

需要 JDK 17 和 Android SDK 34。最低支持 Android 8.0。

```bash
./gradlew testDebugUnitTest assembleDebug
NODELOC_LIVE_READS=1 ./gradlew testReleaseUnitTest --rerun-tasks
APP_VERSION=0.3.5-dev APP_VERSION_CODE=84 ./gradlew assembleRelease
```

普通测试使用固定样本与本地 MockWebServer 检查请求。设置 `NODELOC_LIVE_READS=1` 才会执行线上游客只读检查。测试无需提供账号或口令。上线前请在真机验证验证码、浏览器回调、登录后的互动和系统通知。

APK 位于 `app/build/outputs/apk/`，`universal` 包覆盖全部构建架构。项目已有的公开测试签名无法证明发行来源。发布者应使用私有签名并规划已有安装的升级兼容性。

## 代码结构

- `data/v1/Wire.kt` 定义接口字段，选自官方 MIT 协议代码，授权声明见 [LICENSE-NodeLoc](LICENSE-NodeLoc) 及 APK 的 assets。
- `data/v1/Transport.kt` 负责 HTTP 请求、取消、鉴权与事件流。站点凭据与第三方 GIF 服务隔离。
- `data/v1/Mapping.kt` 和 `data/DiscourseApi.kt` 将 v1 接口数据映射到已有界面。入口保留旧类名，便于维护调用方。
- `ui/AppRoot.kt` 管理页面与转场，`ui/screens` 和 `ui/components` 实现 Compose 界面。

[更新日志](CHANGELOG.md) · [设计参考](https://lezi-fun.github.io/nodeloc-app/design/) · [品牌规格](research/brand-spec.md)
