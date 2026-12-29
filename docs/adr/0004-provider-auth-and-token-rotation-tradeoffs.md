# ADR-0004: Provider 认证与令牌轮换约束

- **状态**: 已生效
- **涉及代码**: `app/AppContainer.kt`, `core/network/ProviderHttpClient.kt`, `providers/codex/**`, `providers/grok/**`, `providers/claude/**`, `providers/common/auth/OAuthTokenClient.kt`, `providers/zai/**`, `providers/zaibalance/**`, `providers/minimax/**`, `providers/kimi/**`, `providers/kimicode/**`, `refresh/NeedsReauthPolicy.kt`, `ui/auth/WebViewAuthScreen.kt`, `ui/navigation/QuotaMeterNavHost.kt`, `ui/quota/QuotaWindowLabels.kt`

## 决策与厂商约束

### 1. Codex 登录与刷新策略
- **仅外部浏览器 device-code 流程**: 禁止内嵌 WebView、手工填凭证或新导入 `auth.json`；既有已保存的 OAuth 会话（含历史 `auth.json` 迁移）保持可刷新且不自动删除。
- **Cloudflare 挑战快速失败 vs 普通 403/404 兼容**: `CodexDeviceCodeClient` 检测到 `cf-mitigated` 响应头（与状态码无关，`ProviderHttpResponse` 已转小写）或 HTML challenge 特征时立即终止轮询并提示；无 challenge 特征的普通 403/404 保持 `Pending`，以兼容部分部署用 403/404 表达 `authorization_pending`。
- **仅在临近过期时刷新 token**: `CodexRefreshProvider` 不在每次轮询刷新 token，只在过期前窗口或遇到 401/403 后刷新一次，避免高频率轮换在失败时丢失新 refresh token。
- **连续失败重登策略（`NeedsReauthPolicy`）**: 单次 401/403 可能是瞬时抖动或轮换竞态，连续两次认证失败才将账号标为 `NeedsReauth`；缺失会话、解密失败或 refresh token 被拒则立即标记。
- **位置窗口标签按真实时长解析**: Codex 的 `primary_window` / `secondary_window` 为位置槽位（当 5 小时窗口取消时 `primary_window` 可能承载周额度）。`QuotaWindowLabels` 对 `five_hour` / `weekly` 按上报 `durationSeconds` 解析展示标题，避免误标。

### 2. xAI / Grok 令牌轮换与发现边界
- **强制禁用 OkHttp 传输重试**: xAI 每次 `refresh_token` 授权都会轮换 refresh token。若网络响应在传输层丢失而 OkHttp 自动重放请求，服务端会因旧令牌已失效而作废新令牌。`GrokTokenRefresher` 默认且必须使用 `ProviderHttpClient.noRetry()`。
- **信任域与容错解析**: OIDC 发现的端点必须留在 `auth.x.ai`，而设备验证页位于一等宿主 `accounts.x.ai`，二者同时受信任；`expires_in` 兼容整数、浮点与字符串形式，避免字段格式漂移丢弃已轮换的令牌对；缺少 `expires_in` 时保持未知，不用 `id_token` 过期时间替代。

### 3. Claude 与非 Codex WebView 兼容约束
- **Claude 外部浏览器 + loopback（主路径）与独立粘贴回退**: Claude Code CLI 公共客户端（`9d1c250a-e61b-44d9-88ed-5944d1962f5e`）使用 `http://localhost:<port>/callback` 回调，因此复用 `OAuthLoopbackViewModel` + `LoopbackCallbackServer`（socket 仍绑定 `127.0.0.1`，仅 `redirectUri` 使用 `localhost`）+ `PkceAttemptStore` + `OAuthCallbackReturnActivity` 作为主路径，并携带 `appendStateToCode = true` 将 `code#state` 传给 `ClaudeSessionImporter`（Antigravity 保持 `127.0.0.1` 与纯 `code` 不变）。交换请求发往 `https://claude.ai/v1/oauth/token`（JSON 请求体并附带 `state` 与一致的 `redirect_uri`）。回退入口「改用授权码登录」单独打开 `redirect_uri=https://console.anthropic.com/oauth/code/callback` 的授权 URL 并仅在 ViewModel 内存中保存待提交授权码（不写入 `rememberSaveable`）。已移除不再使用的 `WebViewAuthConfig.OAuthIntercept`。
- **Cursor 外部浏览器授权轮询（主路径）与 WebView Cookie 回退**: 参照 `token-monitor` 移植 `https://cursor.com/loginDeepControl` + `GET https://api2.cursor.sh/auth/poll`（`404`/`202` 视为 pending，有界超时与连续网络失败上限，永不记录或回显含 PKCE verifier 的轮询 URL），经 `AppContainer` → `QuotaMeterApp` → `MainActivity` → `QuotaMeterNavHost` 注入；成功后归一化为 `<userId>%3A%3A<accessToken>`。因该内部端点无公开契约，同屏保留内嵌 WebView Cookie 捕获作为回退。浏览器授权得到的非 `web` 会话在到期前 7 天（或短会话半衰期）通过无重试客户端 `POST https://api2.cursor.sh/oauth/token` 续期并在请求额度前以 `replaceIfMatches` 落盘，`shouldLogout=true` 映射为重登错误，其他失败则保留当前令牌继续刷新。
- **非 Codex 内嵌 WebView 兼容配置（`WebViewAuthScreen`）**:
  - 去掉默认 User-Agent 中的 `; wv` 与 `Version/x.y` 标记以通过 Google 登录与 Cloudflare 检测。
  - `AndroidView` 下固定占满父容器高度，防止 `height: 100dvh` 页面（Kimi）折叠为 0。
  - Claude 授权白名单同时包含 `claude.ai` 与 `claude.com`；重载时清空错误提示并重置拦截状态以支持失败后重试。
  - Cursor Cookie 捕获同时检查 `cursor.com` 与 `www.cursor.com`，并在 `CursorSessionImporter` 中归一化 `::` 为 `%3A%3A`、剥离可选引号。
  - Cookie 捕获页启用软件渲染层以避免 Compose `AndroidView` 硬件层偶发白屏，并绑定顶部重载按钮与主框架 `onReceivedError` 提示；Google OAuth 页面保留硬件层，因为软件层会纵向压缩长登录页（该软件层兼容为已知平台绕过，跟踪于内部待办清单）。
  - Kimi 进入 `/code`（跳过会破坏弹窗按钮的重定向页 `/code/console`），并在登录前会写入访客 `kimi-auth`，因此仅在用户点击确认时读取。
  - Claude 授权页要求 `document.hasFocus()` 才启用按钮，加载完成时主动请求焦点。
  - Antigravity 回调 `oauth_code_missing` 映射为明确提示；受系统进程冻结限制，loopback 登录期间仅豁免 `OAuthLoopbackKeepAliveService`（`foregroundServiceType="shortService"`、`exported=false`、`START_NOT_STICKY`、无 wake lock、无敏感信息、仅在 `FOREGROUND_SERVICE` 基础权限下运行），打开浏览器前启动，成功/失败/超时/切换授权码/离开页面/`onTimeout` 立即停止。若服务不可用或超时，服务端会先排空 socket backlog 中的排队请求，且保留当前 attempt 以支持粘贴卡住的 loopback 回调地址或官方 `https://antigravity.google/oauth-callback` 手动授权码回退（仅保存在 ViewModel 内存）。

### 4. 其他厂商额度接口约束
- **Claude**: usage 请求对 `429` 映射为可重试网络错误（`claude_rate_limited_429`），绝不触发重登；窗口兼容 `utilization` 与 `used_percentage`；额外用量优先读取自描述货币对象 `spend`（按 `exponent` 缩放），回退旧字段 `extra_usage` 时尊重 `decimal_places` 且要求 `used_credits` 存在，并优先由金额计算百分比（避免 `utilization` 0–1 / 0–100 混用与无限额账号的占位 `0%`）。
- **Antigravity**: HTTP `429` 在 `loadCodeAssist`/`onboardUser`/`retrieveUserQuotaSummary`/`fetchAvailableModels`/`retrieveUserQuota` 视为终端可重试网络错误（`antigravity_rate_limited_429`），不再继续回退到备用域名或端点；`retrieveUserQuota` 的普通 `403`（非 Google 账号验证）归类为权限网络错误（`antigravity_permission_denied_403`）而非重登；摘要 `resetTime <= 1970-01-01T00:00:00Z` 视作无重置时间。
- **Cursor**: `plan.enabled == false` 且 `overall.enabled == true` 时回退到 `overall`；跳过 `onDemand.enabled == false`；按需额度优先使用 `used / limit` 原始比例避免四舍五入误差；缺少 `used` 且无 `totalPercentUsed` 时标记为 `Missing` 而非猜测 `0%`；解析 `billingCycleStart`/`billingCycleEnd`（兼容秒/毫秒/ISO）填充 `resetAt` 与 `limitWindowSeconds`。
- **bigmodel / z.ai**: `ZaiBalanceClient` 对 HTTP 200 下响应体返回 `1000` / `1001` / `401` 映射为重登错误；`ZaiBalanceMapper` 使用 `BigDecimal` 格式化两位小数以处理 `0E-9` 科学计数法。`ZaiQuotaClient` 与 `GrokBillingClient` 采用 JSON 树防御解析，容忍缺字段与数字/字符串类型漂移。
- **MiniMax**: `current_*_usage_count` 表示剩余额度（`used = total - remaining`），`total_count == 0` 时改用百分比字段；过滤 `status == 3`（无权限能力，避免未订阅功能显示 100% 虚高）；当剩余计数与百分比同时缺失时保持 `Missing`（模型分桶直接跳过），不再猜测剩余 `0`。
- **Kimi / Kimi Code**: 周期配额在接口未上报真实周期长度时保持中性周期标签，不伪造周/月时长；计数窗口在 `used` 与 `remaining` 同时缺失时不再猜测 `0`（Kimi 标记 `Missing`，Kimi Code 跳过该窗口）。
- **高权限 OAuth scope 与多账号说明**：受限于上游官方第一方客户端注册约束，Claude 请求 `org:create_api_key user:profile user:inference`、Antigravity 请求 `cloud-platform`、`userinfo.email`、`userinfo.profile`、`cclog` 与 `experimentsandconfigs`（并附带 `access_type=offline` 与 `prompt=select_account consent` 以支持连续选择多个 Google 账号且稳定签发 refresh token；回调 loopback 忽略不匹配 `state` 的外部请求而不中断有效登录流；通过 `userinfo` 归一化邮箱派生 `sha256` `providerAccountId` 实现同账号幂等更新与重登校验）、Grok 请求 `openid profile email offline_access grok-cli:access api:access`；这些刷新令牌在后台静默刷新需求下不启用逐次生物识别弹窗（见 ADR-0001），使用前应充分评估账户风险。
- **已移除遗留类型**：旧路径 `ApiKeyLoginUseCase` 已删除，生产与测试统一使用 `SessionLoginUseCase` 执行带边界锁与 `NonCancellable` 补偿的凭证提交。
