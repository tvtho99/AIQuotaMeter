# ADR-0003: Antigravity Cloud Code PA 与 proto3 额度语义

- **状态**: 已生效
- **涉及代码**: `providers/antigravity/network/AntigravityQuotaClient.kt`, `providers/antigravity/dto/AntigravityQuotaSummaryDto.kt`, `providers/antigravity/dto/AntigravityQuotaResponseDto.kt`, `providers/antigravity/mapper/AntigravityQuotaMapper.kt`

## 背景

Antigravity（Gemini Code Assist）使用 Google 内部 Cloud Code PA 接口，响应体遵循 proto3 JSON 序列化规则，且不同账号和层级在分组摘要接口与逐模型接口上的数据完整性不一致。

## 决策与厂商约束

1. **项目引导链（`:loadCodeAssist` + `:onboardUser` + `projectId` 缓存）**: 请求额度前先调用 `:loadCodeAssist` 解析账号层级；若未返回 `cloudaicompanionProject` 且会话尚未缓存 `projectId`，才通过 `:onboardUser` 与有界轮询解析并回写到加密会话，避免重复引导。所有请求携带 `Bearer` token 与 Hub client-family User-Agent（服务端校验）。Hub UA 的**版本号被服务端门控**（2026-12-12 对生产实测，GitHub issue #16）：`antigravity/hub/2.15` 及以下时 `:retrieveUserQuotaSummary` 只返回 Claude/GPT 组且全满无 `resetTime`，完全不含 Gemini 组，`fetchAvailableModels` 也只剩 1 个 `gemini-4` 条目；`2.18` 起 Gemini 组（`gemini-weekly`/`gemini-5h`，带真实 `remainingFraction` 与 `resetTime`）与完整 Gemini 4 模型表（Neon/Carbon/Hydrogen）同时出现。`hub/` client-family 段必须保留（无 `hub/` 段的 UA 同样拿不到 Gemini 组）。因此 UA 固定为 `antigravity/hub/2.39.0 android/arm64`，随桌面端大版本节奏维护。
2. **主路径与静默回退链**:
   - 主路径优先调用 `https://daily-cloudcode-pa.googleapis.com` 的 `:retrieveUserQuotaSummary`，无有效摘要或非鉴权错误时回退到 `https://cloudcode-pa.googleapis.com` 的同一接口，读取按模型家族与时间车道分组的 5 小时 / 周窗口。
   - 若摘要接口失败、解码异常、返回普通 `403 PERMISSION_DENIED` 或未返回有效已知额度，静默回退到 `:fetchAvailableModels`（依次尝试 prod 与 daily），不直接判为刷新失败；若 `:fetchAvailableModels` 也返回普通 403，则回退到 `:retrieveUserQuota`。
   - 当 `:fetchAvailableModels` 返回疑似全满（all-full）的占位结果时，额外请求 `:retrieveUserQuota` 并合并 `buckets` 校验。
   - 任意端点返回 HTTP `401` 立即映射为 `QuotaError.AuthRequired`；返回 `403` 且错误信息明确要求用户在 `accounts.google.com` 验证账号时立即映射为 `antigravity_verification_required_403`（不透传回调 URL）。
3. **proto3 JSON 默认值省略语义**:
   - proto3 序列化会省略默认值 `0.0`。因此某模型或 bucket 缺失 `remainingFraction` 不代表字段损坏或不可用，而是代表剩余额度为 `0.0`（100% 已耗尽）。
   - `AntigravityQuotaSummaryDto.hasKnownQuotaSummary()` 与 `AntigravityQuotaMapper` 保留缺失 `remainingFraction` 的有效桶并映射为 `usedPercent = 100`；`resetTime` 为空时保留条目并将 `resetAt` 置为 `null`。
   - 对同一模型出现多条记录时，保留 `remainingFraction` 最低（最受限）的一条；相同窗口多个分桶保留最饱满值或按契约合并。
4. **家族分组、过滤与车道回退规则**:
   - 丢弃内部与补全模型（`chat_*`, `tab_*`, `*-agent`, `*-image`）。
   - 仅 `gemini` 归入 Gemini 家族，其余（`claude`, `gpt-oss` 等）归入内部 `claude_gpt` 家族（界面展示为 Claude）。展示排序固定为 Gemini 在前，Claude 在后，不按使用率重排。
   - 摘要车道优先看显式 `window` / id / title；无法匹配文本时依据 `resetTime` 距抓取时刻的距离归类（6 小时内归 5h，7.5 天内归 weekly，含边界以容忍时钟与请求耗时误差），其余保留为 cycle 车道。
