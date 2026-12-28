# 记账本（安卓App）

一个简单好用的手机记账软件，数据只存在手机本地，不联网、不上传。

## 功能

- **记一笔**：日期（默认今天，可改）＋ 收入/支出 ＋ 金额 ＋ 内容
- **明细列表**：按日期倒序，点一条可修改，长按可删除
- **本月统计**：顶部自动显示本月收入、支出、结余
- **导出表格**：一键导出 CSV 文件（带合计行，Excel/WPS 直接打开不乱码），可保存到文档、发微信、发邮件

## 下载安装

1. 打开本仓库的 [Releases](../../releases/latest) 页面
2. 下载 `jizhang.apk`
3. 传到安卓手机安装（安装时允许“未知来源应用”）

## 自动编译

每次 push 到 main 分支，GitHub Actions 自动编译并把新 APK 发布到 Releases（标签 latest），无需本地配置安卓环境。

## 本地编译（可选）

需要 JDK 17 + Android SDK 34：

```
gradle assembleDebug
```

产物：`app/build/outputs/apk/debug/app-debug.apk`

## 技术说明

- Java + Android SDK 34，minSdk 26（Android 8.0+）
- 存储：SQLite（应用私有目录）
- 导出：FileProvider 分享 CSV（UTF-8 带 BOM）
- 无任何网络权限，隐私安全
