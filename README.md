<div align="center">

<a href="https://github.com/ljf615871722/mihon-fork/releases">
    <img src="./.github/assets/logo.png" alt="枫漫 logo" title="枫漫 logo" width="80"/>
</a>

# 枫漫

### 个人自用漫画阅读器

基于 Mihon v0.21.3 的个人 fork，仅供自用。

[![License: GPL-3.0](https://img.shields.io/badge/License-GPL--3.0-0877d2)](./LICENSE)
[![Release](https://img.shields.io/github/v/release/ljf615871722/mihon-fork?label=Release)](https://github.com/ljf615871722/mihon-fork/releases)

</div>

## 这是什么

枫漫是 Mihon 的个人 fork，名字和图标都已换成枫漫，界面和功能按自己的使用习惯改过。只在自己手机上用，不公开分发。

## 下载安装

- 去 [Releases](https://github.com/ljf615871722/mihon-fork/releases) 下载最新版的 APK，例如 `fengman-v4.6.2-arm64-v8a.apk`。
- 仅支持 arm64-v8a，需要 Android 8.0 或更高。
- 各版本使用同一固定签名，可直接覆盖安装，不用卸载重装。

当前版本：V4.6.2（versionCode 46）。

## 功能

Mihon 原有的功能都保留：

- 本地阅读漫画、条漫。
- 可配置的阅读器：多种阅读模式、阅读方向。
- 追踪器支持：MangaBaka、MyAnimeList、AniList、Kitsu、MangaUpdates、Shikimori、Bangumi、Hikka。
- 分类管理书架，定时更新书库。
- 亮色 / 暗色主题，本地备份。

Fork 改动：

- 应用名改为枫漫，启动图标为深紫底金色 H。
- 按作者自动分组、动态分组视图（作者 / 标签 / 来源 / 状态 / 语言），不改数据库。
- 全部分组快速跳转，支持搜索和计数。
- 液态玻璃底栏和顶栏。
- 界面标签全部使用中文。
- 全局搜索优化：跨源合并去重、搜索历史、源状态角标、筛选即时生效。
- 书架显示模式：紧凑网格 / 舒适网格 / 仅封面 / 列表。
- 详情页相关推荐、封面取色主题、订阅 Feed、更新列表按来源分组。
- 检查更新比较修正。

## 扩展源

枫漫没有内置扩展商店，扩展仓库地址需手动添加一次：

```
https://github.com/keiyoushi/extensions/raw/repo/index.pb
```

添加方法：浏览 → 扩展 → 添加仓库，粘贴上面的地址，然后搜索安装需要的扩展。

## 声明

本应用不托管任何内容，与内容提供方无任何关联。

## 致谢

感谢 Mihon 开源项目及所有贡献者，本 fork 基于 Mihon v0.21.3 开发。

## License

This fork (the "Fengman" fork) is distributed under the **GNU General Public License v3.0**.
See [LICENSE](./LICENSE) and [NOTICE](./NOTICE) for the full terms and attribution.

<pre>
Copyright © 2015 Javier Tomás
Copyright © 2024 Mihon Open Source Project
Copyright © 2026 Fengman fork contributors

This program is free software: you can redistribute it and/or modify
it under the terms of the GNU General Public License as published by
the Free Software Foundation, either version 3 of the License, or
(at your option) any later version.

This program is distributed in the hope that it will be useful,
but WITHOUT ANY WARRANTY; without even the implied warranty of
MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
GNU General Public License for more details.

You should have received a copy of the GNU General Public License
along with this program.  If not, see &lt;https://www.gnu.org/licenses/&gt;.
</pre>

Portions of this project are derived from Mihon, which is licensed under the
Apache License, Version 2.0. Those portions remain under their original
Apache-2.0 terms; see [NOTICE](./NOTICE) for details.
