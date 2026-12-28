# Fish Loom 更新日志

## 未发布

- 修复多项目测试筛选错误，避免推送标签时重复运行测试。macOS 测试改为手动扩展测试。

## 1.1.0

- 支持数据生成（DataGen）和服务端 GameTest。
- 在开发环境中注入 FishLoader 声明的接口，并重映射随附的 NeoForge 类。

## 1.0.1–1.0.5

- 新增 MITE R195 支持，隔离不同版本的运行目录。
- 支持 Intermediary 开发、打包的 MCP 映射和自定义 Tiny v2 映射。
- 修复启动时的资源检查，完善客户端 API、LWJGL 2 和旧版 FishLoader 的依赖配置。
- 支持在开发环境中重映射 FishLoader 内置模块。

## 1.0.0 · 从 Fabric Loom 迁移

- 基于 Fabric Loom 适配 Minecraft 1.6.4，支持离线组装 MITE R196 并自动配置 FishLoader。
- 支持 MCP 与 Yarn 之间的模组、Mixin 和访问扩展器重映射。
- 支持生成源码和 IDE 运行配置，直接启动客户端和独立服务端。
