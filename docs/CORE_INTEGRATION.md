# Rust Core v1.0.0 接入说明

## 固定依赖

发布地址：https://github.com/xiaobei206/beixiaoguo-core-rust/releases/tag/v1.0.0

Android artifact：beixiaoguo-core-android.aar

SHA-256：15deee2ac5867ef2c8094ca83f94c5bc2348e3ddb99a6944055b8609eaad0cc5

- Gradle 不从可变 main 分支构建 Core。
- scripts/fetch-core-aar.sh 下载 AAR 并严格校验摘要；CI 必须运行该脚本。
- 两个 app 模块直接打包官方 AAR；library modules 仅 compileOnly，防止把 AAR 嵌套进另一个 AAR。
- Core 的第三方 notice 构建时复制到两个应用的 assets，应用内可以查看。

## Host callback

AndroidHttpHostCallbacks 只实现 Core Host API 契约的低层 HTTP exchange：
- 支持 HTTP/HTTPS；不自动跟随重定向。
- 透传 Core 给出的 method、headers、body 和 timeout。
- 对响应体大小设置硬限制；响应状态、headers、body 交回 Core 决定业务含义。
- sign() 和 registrationEncode() 返回 null，选择 v1.0.0 内置 Rust V103 实现。
- cancelAll() 尽力断开正在进行的 HTTP 请求；close() 关闭适配器并取消活跃连接。

Host callback 必须能被多个 native worker 并发调用。不要在 callback 内重写签名、注册响应、目录结果或播放解析结果。

## 已接入的 Core API

- discoverCatalog(channel, cursor)
- searchCatalog(query, cursor, pageSize)
- searchSuggestions(prefix)
- mergeSearchSuggestions(requestJSON)
- filterForYouFeed(requestJSON)
- getSeriesDetail(seriesID)
- resolvePlayback(episodeID, optionsJSON)
- startMediaProxy(url) / stopMediaProxy()

JNI/Core 的阻塞调用必须放在 IO dispatcher，不能在 Compose 主线程执行目录网络请求。

## 受保护媒体代理

- 只有 Core 返回 protected=true 的资源才尝试开启代理；应用不得猜测或伪造 X-BXG-Capability。
- startMediaProxy() 返回的 capability 只留在内存中的 request header，不写日志，不写偏好设置，也不经分析事件上报。
- 切集、换来源或结束会话时执行 stopMediaProxy()。
- 代理不支持的加密布局应由 Core 显式失败；应用不得把失败误报为普通明文流已成功处理。


## Client constructor profile argument

`BeixiaoguoClient.newClient(deviceJSON, profileJSON, hostCallbacks)` 的第二个参数是可选的初始 **profile JSON 字符串**，不是本地文件路径。传空字符串代表使用 Core 的默认初始 profile；不要传入 `context.filesDir`。Core 的持久化能力必须按 Rust Core v1.0.0 的实际存储契约单独设计，不能把路径猜测写进构造参数。
