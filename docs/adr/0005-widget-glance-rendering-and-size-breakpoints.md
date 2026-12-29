# ADR-0005: Glance 微件渲染与尺寸断点

- **状态**: 已生效
- **涉及代码**: `widget/WidgetLayoutVariant.kt`, `widget/WidgetStatusGlowRenderer.kt`, `widget/QuotaMeterWidget.kt`, `widget/WidgetQuotaStatePreferences.kt`, `widget/WidgetQuotaStateUpdater.kt`, `widget/WidgetConfigurationScreen.kt`, `ui/components/QmLiquidGlassSurface.kt`

## 决策与平台约束

1. **状态光条使用预渲染位图（`WidgetStatusGlowRenderer`）**: Jetpack Glance / `RemoteViews` 不支持在桌面微件内部运行实时高斯模糊修饰符，因此左侧状态光条在应用内预渲染为带模糊光晕与实心内核的双层位图后交付微件展示。
2. **`SizeMode.Responsive` 参考尺寸高于桌面网格声明最小值**:
   - Launcher 上 3 列格子实际宽度通常在 250dp 到 280dp 之间，1 行高度约 100dp。
   - 若将 4 列或 2 行参考尺寸贴着系统最小值声明，宽敞的 3 列或 1 行微件会被误匹配到更大的 4 列/2 行布局。
   - 因此 `WidgetLayoutVariant` 将窄/宽参考宽度拉大到 `180dp` / `300dp`，单账号短/高参考高度保持 `60dp` / `150dp`，确保 `fromSize()` 映射与 Glance 宿主选型一致。
   - 多账号模式复用同一套宽度断点并扩展高度档位为 `60dp` / `150dp` / `240dp` / `320dp` / `400dp`（共 2×5 = 10 个参考尺寸，低于 `SizeMode.Responsive` 的 16 个上限）。
   - 多账号单次最多选择 `WIDGET_MAX_ACCOUNTS = 6` 个账号，行数随高度递增（1/2/3/4/6），超出部分显示 `+N`；窄宽度隐藏重置时间以防裁切。
3. **只读本地裁剪状态、向后兼容与不序列化资源 ID**:
   - 微件不直连网络、Provider 或解密会话，配置特定账号时也仅读取已落盘的 `QuotaSnapshot`。
   - 品牌图标在读取 `WidgetQuotaStatePreferences` 时按 `providerId` 动态解析，不持久化 Android 资源 `R.drawable.*` 整数 ID（跨构建不稳定）。
   - 偏好读取兼容旧版单账号键（`widget_config_provider_id` / `widget_config_local_account_id`）；新版多账号配置写入 `widget_config_accounts`。
   - 删除多账号微件中的某个账号时，仅移除该账号并保留其余账号。
   - 耗尽窗口（`remaining <= 0`）在配置页与渲染页使用同一可用性谓词，保证用户已选中的 0% 窗口仍正常渲染而不丢失配置。
5. **配置页容错与防静默关闭**:
   - `QuotaMeterWidgetConfigurationActivity` 将加载失败、存储失败与渲染失败分离：加载失败显示可见错误与重试/先添加微件按钮（绝不静默 `finish()`）；存储成功后渲染失败不取消添加；`setHideOverlayWindows(true)` 异常被捕获并仅记录异常类名。
   - 无账号或账号尚无快照时也允许直接保存添加，避免 Save 按钮永久禁用。
4. **暗色导航胶囊跳过 `QmDeve` 玻璃着色器**: `QmLiquidGlassSurface` 所用着色器的 `whitePoint` 不可从外部配置，会将折射边缘提亮为白色。在细长暗色底部导航栏上会产生刺眼白边，因此暗色导航栏降级为纯主题可控的背景与高光层。
