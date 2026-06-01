# BLE_RPS

BLE_RPS 是一个基于 BLE 中文 API 的 Android 双机剪刀石头布示例项目。

Android 工程位于 [`android/`](android/) 目录。

## 当前版本

- 当前验收版本：`v1.0.30`
- 示例 App：`rock_paper_scissors`
- BLE 库模块：`ble_chinese_api`

## 项目用途

本项目用于验证两台 Android 设备之间通过 BLE 完成：

- 自动发现附近设备
- 建立双机通信
- 收发剪刀石头布对战消息
- 处理断开、重连和 UI 状态恢复

## 已验证测试

`v1.0.30` 已完成本地双机真机测试：

- 剪刀 / 石头 / 布 `3 x 3` 胜负/平局矩阵，共 9 轮
- 未出拳时断开
- 一方已出拳时断开
- 双方已出拳并显示结果后断开
- 断开后重新连接并重新开始对战
- 主动断开后，本机出拳按钮立即隐藏

## 构建方式

在仓库根目录执行：

```powershell
cd android
.\gradlew.bat :rock_paper_scissors:renameApk
```

构建完成后，debug APK 位于：

```text
android/rock_paper_scissors/build/outputs/apk/debug/
```

示例文件名：

```text
rock_paper_scissors-v1.0.30-debug.apk
```

## 使用方式

1. 在两台 Android 设备上安装同一版本 APK。
2. 两台设备都点击“开始连接”。
3. 双方进入“已连接！请出拳”后，分别选择“石头 / 剪刀 / 布”。
4. 双方出拳后显示胜负/平局结果。
5. 点击“再来一局”可开始下一局。
6. 任一设备点击“断开”后，对端会回到“对手已断开，正在寻找对手”。

## 测试建议

推荐按出拳矩阵测试：

| A 设备 | C 设备 |
| --- | --- |
| 石头 | 石头 / 剪刀 / 布 |
| 剪刀 | 石头 / 剪刀 / 布 |
| 布 | 石头 / 剪刀 / 布 |

完成 9 轮后，再分别测试未出拳、一方已出拳、双方已出拳三个状态下的断开/重连。

更多 Android 工程细节见 [`android/README.md`](android/README.md)。
