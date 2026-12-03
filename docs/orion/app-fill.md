# Orion App 内重新提交填写表

> 说明：#3933 是早期通过 API 预生成的临时 Issue，已关闭并标为重复。正式提交请在 Orion Store App 的提交表单中填写下表；点“生成 GitHub Issue”后，App 才会记录本地提交次数与 XP，随后在浏览器打开新 Issue 并提交。

## 基础选择

- 平台：Android
- 来源模式：From repo / 从仓库（不要选 Obtainium）

## 1. Source（仓库地址）

- Repo URL: `https://github.com/luogen-vip/GitHubPro`

## 2. Details（详情）

- Name: `GitHub Pro`
- Category: `Development`
- Author: `luogen-vip`
- App ID: 自动生成，应为 `github-pro`

## 3. Store listing（商店展示）

- Description:
  `Native Android GitHub client for repositories, code, issues, pull requests, Actions workflows, releases, discussions, notifications and accelerated downloads. Built with Kotlin and Jetpack Compose.`
- Icon URL:
  `https://raw.githubusercontent.com/luogen-vip/GitHubPro/main/assets/icons/icon-512.png`

## 4. Release（发布识别）

- Package name: `com.luogen.ghpro`
- 打开 Release keyword 手动开关
- Release keyword: `GitHubPro`

## 5. Screenshots（至少 3 张直链）

1. `https://raw.githubusercontent.com/luogen-vip/GitHubPro/main/assets/screenshots/1-home.png`
2. `https://raw.githubusercontent.com/luogen-vip/GitHubPro/main/assets/screenshots/2-workflow.png`
3. `https://raw.githubusercontent.com/luogen-vip/GitHubPro/main/assets/screenshots/3-issue.png`

## 提交动作

1. 在 Orion App 内确认以上字段与三张截图缩略图正常显示。
2. 点击 `Generate GitHub issue / 生成 GitHub Issue`。
3. 弹出提示后点击 `Open GitHub issue / 打开 GitHub Issue`。
4. 在浏览器中确认 Issue 正文 JSON 与 `docs/orion/submission.json` 一致，然后提交 Issue。
5. 新 Issue 提交后，把链接回填到本目录的 `submission-issue-url.txt`。
