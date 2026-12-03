# GitHub Pro

GitHub Pro 是一款原生 Android GitHub 客户端，使用 Kotlin 与 Jetpack Compose 构建，通过 GitHub REST API v3 与 GraphQL API v4 访问仓库、代码、议题、Pull Request、Actions 工作流、发行版、讨论、通知与用户信息，并提供文件下载加速、后台监控和本地通知。

- **包名：** `com.luogen.ghpro`
- **最低系统：** Android 8.0（API 26）
- **作者：** [luogen-vip](https://github.com/luogen-vip)

## 截图

| 首页与仓库概览 | Actions 工作流运行 | 议题详情 |
|---|---|---|
| ![首页](https://raw.githubusercontent.com/luogen-vip/GitHubPro/main/assets/screenshots/1-home.png) | ![工作流](https://raw.githubusercontent.com/luogen-vip/GitHubPro/main/assets/screenshots/2-workflow.png) | ![议题](https://raw.githubusercontent.com/luogen-vip/GitHubPro/main/assets/screenshots/3-issue.png) |

## 功能概览

### 仓库与浏览
- 我的仓库、私有仓库、协作仓库与组织仓库列表，支持分页加载。
- 仓库、用户、代码与议题搜索，支持语言过滤和更新时间、推送时间、名称、Star 数排序。
- 仓库详情：描述、Topics、默认分支、许可证、体积、创建与更新时间、主页、归档与复刻标记。
- 语言占比按仓库真实字节数计算，并以彩色堆叠条展示。
- Star、Fork、Watch 与复刻操作；Star、Fork、Watch、关注者与贡献者列表可查看。
- 新建仓库、编辑仓库描述、主页、Topics、可见性、归档和功能开关；支持仓库改名与真实删除（需二次确认）。

### 代码与文件
- 分支切换、目录浏览、面包屑路径和文件内容查看。
- 在线编辑文件、新建文件、删除文件并提交到 GitHub。
- 单个文件下载、源码 ZIP 下载，以及大文件与 Git LFS 场景提示。
- 文件搜索、语法高亮、代码自动换行与图片/视频/文本预览。

### 议题、Pull Request 与讨论
- 议题列表、标签、评论、作者、时间；新建、关闭、重开、锁定讨论与发表评论。
- PR 列表、分支对比、增删行数、改动文件与 diff 片段。
- PR 合并、关闭、重开、批准与评论。
- Discussions 列表、分类、回复数、采纳答案、详情与回复。

### Actions、发行版与通知
- 工作流列表、手动触发、运行状态、事件、分支、发起人与运行编号。
- 运行详情展示 Job、Step 状态与耗时；支持重跑、取消、删除运行、下载产物和日志 ZIP。
- 发行版列表、标题、说明、正式版/预发行/草稿标记、下载次数与附件。
- 新建发行版、上传附件、复制链接、删除附件与发行版。
- GitHub 通知列表、未读/全部筛选、单条已读、全部已读、长按多选与清理。
- 前台监控服务按设定间隔检查通知、仓库动态、工作流与发行版变化，并在本地发出通知。

### 下载与辅助
- 内置下载镜像列表，支持添加、删除和恢复默认镜像。
- 多线程分片下载、Range 请求探测、镜像回退、断点重试与下载进度通知。
- APK 可直接调起系统安装器；图片、视频、文本和压缩包可在应用内预览或交给系统打开。
- 仓库/用户订阅与关注管理、收藏夹、状态设置、API 额度查看、翻译辅助与深浅色主题。

## 登录方式

1. **访问令牌登录（推荐）**：在 GitHub 生成 Personal Access Token，按需勾选 `repo`、`workflow`、`notifications`、`user`、`delete_repo`、`write:discussion` 等权限后粘贴到应用内。
2. **网页设备授权登录（OAuth Device Flow）**：按页面提示创建 OAuth App 并启用 Device Flow，填入 Client ID，应用显示设备码后完成授权。

令牌仅保存在本机应用私有存储，不上传到第三方应用服务器；下载镜像仅用于文件获取，不接收登录令牌。

## 技术栈

- Kotlin 1.9.24 / AGP 8.5.2 / Gradle 8.7
- Jetpack Compose Material 3
- OkHttp 4.12 + Gson
- Coil 图片加载
- WorkManager 后台同步
- Media3 ExoPlayer 视频预览

## 构建

```bash
export ANDROID_HOME=/path/to/android-sdk
./gradlew assembleRelease
```

## 限制说明

- GitHub API 不支持修改用户名，也不支持删除议题；议题只能关闭或锁定。
- Contents API 对单文件编辑大小存在官方限制，超大文件需要下载后处理。
- 工作流产物与日志必须使用官方 API 原地址和授权信息下载，镜像下载不适用这两类资源。
- 后台监控依赖系统前台服务与后台运行权限；部分厂商系统可能冻结应用进程，从而延迟通知检查。

## 更新日志

各版本变更说明见 [`CHANGELOG.md`](CHANGELOG.md)。

## Orion 上架资料

Orion 目录条目参考见 [`docs/orion/submission.json`](docs/orion/submission.json)。图标与截图存放在 `assets/` 目录，使用仓库 `main` 分支上的 Raw 链接。
