# 第三方声明

## 依赖

| 项目 | 许可证 | 地址 |
| --- | --- | --- |
| Jetpack Compose、AndroidX | Apache-2.0 | https://developer.android.com/jetpack/androidx |
| Miuix | Apache-2.0 | https://github.com/compose-miuix-ui/miuix |
| Backdrop | Apache-2.0 | https://github.com/Kyant0/AndroidLiquidGlass |
| Shapes | Apache-2.0 | https://github.com/Kyant0/Shapes |
| MaterialKolor | MIT | https://github.com/jordond/MaterialKolor |
| AboutLibraries | Apache-2.0 | https://github.com/mikepenz/AboutLibraries |
| kotlinx.serialization、kotlinx.coroutines | Apache-2.0 | https://github.com/Kotlin |
| OkHttp 5.5.1、Okio 3.18.1 | Apache-2.0 | https://github.com/square |
| ZeroUI | Apache-2.0 | https://github.com/Nagikun0/ZeroUI |
| EasyTier 2.6.4 | LGPL-3.0 | https://github.com/EasyTier/EasyTier/tree/v2.6.4 |

## ZeroUI

ZeroUI 在构建时按 `zeroui-commit.txt` 中的提交克隆到 `zeroui` 目录，未作修改。其中包含的第三方代码见 ZeroUI 仓库的 `THIRD_PARTY_NOTICES.md`。

## 原生库

`easytier/src/main/jniLibs` 中的 `libeasytier_ffi.so` 与 `libeasytier_android_jni.so` 由 EasyTier 2.6.4 的源码编译而成，以动态库形式加载，未作修改。构建方式见 `tools/easytier/build-jni.sh`，版本与哈希见 `easytier/prebuilt.txt`。

## 资源

`app/src/main/res/drawable-nodpi/campfire_frames.png` 中的篝火图案，以及 `app/src/main/res/drawable-nodpi/ic_shield.webp` 中的盾牌图案，均来自 Minecraft，版权归 Mojang Studios 所有。同目录下的 `level_1.png` 至 `level_12.png`、`checkin_empty.png`、`checkin_experience.png`、`experience_bar_background.png`、`experience_bar_progress.png` 经验条上的数字字形以及设置图标使用的 `item_*.png` 物品图像同样来自 Minecraft，Windows 版使用的同名图像亦然。正版玩家的皮肤头像经 Mojang 的公开服务获取。

`app/src/main/assets/stickers` 中的聊天表情来自 Augenstern-O 整理的 Stickers 合集中的抖音表情，合集以 CC BY 4.0 许可发布，图片经过缩放与格式转换，版权归各自的权利人所有。合集地址：https://github.com/Augenstern-O/Stickers

许可证全文：

- Apache-2.0：https://www.apache.org/licenses/LICENSE-2.0
- LGPL-3.0：https://www.gnu.org/licenses/lgpl-3.0.html
- CC BY 4.0：https://creativecommons.org/licenses/by/4.0/
