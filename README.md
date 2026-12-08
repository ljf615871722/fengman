<div align="center">

<a href="https://github.com/ljf615871722/fengman/releases">
    <img src="./.github/assets/logo.png" alt="枫漫 logo" title="枫漫 logo" width="80"/>
</a>

# 枫漫

### 个人自用漫画阅读器

基于 Mihon v0.21.3 的个人 fork。

[![License: GPL-3.0](https://img.shields.io/badge/License-GPL--3.0-0877d2)](./LICENSE)
[![Release](https://img.shields.io/github/v/release/ljf615871722/fengman?label=Release)](https://github.com/ljf615871722/fengman/releases)

</div>

## 这是什么

枫漫是 Mihon 的个人 fork，名字和图标都已换成枫漫，界面和功能按自己的使用习惯改过。

## 下载安装

- 去 [Releases](https://github.com/ljf615871722/fengman/releases) 下载最新版的 APK，例如 `fengman-4.6.36-arm64-v8a.apk`。
- 仅支持 arm64-v8a，需要 Android 13 或更高。
- **4.6.36 起换了签名证书**：从 4.6.35 或更早版本升级，须先在 App 里备份，再卸载重装（签名不同，无法覆盖安装）。4.6.36 及之后版本之间可直接覆盖安装。

当前版本：V4.6.36（versionCode 78）。

## 功能

Mihon 原有的功能都保留：

- 本地阅读漫画、条漫。
- 可配置的阅读器：多种阅读模式、阅读方向。
- 追踪器支持：MangaBaka、MyAnimeList、AniList、Kitsu、MangaUpdates、Shikimori、Bangumi、Hikka。
- 分类管理书架，定时更新书库。
- 亮色 / 暗色主题，本地备份。

Fork 改动：

- 应用名改为枫漫，启动图标为米白 F、紫蓝渐变。
- 书架按作者分组：分组可设中文备注名、罗马音副标题、封面认人、从书跳作者、置顶/最近；作者页、全局搜索、组内筛选、A–Z 索引；中文别名查库、标题本地翻译（ML Kit 离线）。
- 液态玻璃：顶栏真模糊，卡片、弹窗、底栏磨砂。
- 高清阅读器（可开关）、章节缓存 TTL、WebView 修复。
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
