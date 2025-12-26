# TEN VAD Android Demo

一个基于 TEN VAD (Voice Activity Detection) 的 Android 测试应用，实现类似"汤姆猫"的功能：录音后自动播放。

## 项目简介

这是一个完整的Android示例项目，演示了如何在Android应用中集成TEN VAD库来实现语音活动检测功能。应用能够实时检测用户的语音活动，在用户停止说话后自动播放刚才录制的音频片段。

## 功能特性

- 实时语音活动检测 (VAD)
- 自动检测说话开始和结束
- 说话结束后自动播放录制的音频
- 可视化显示 VAD 概率值
- 状态指示器颜色变化

## 技术参数

- 采样率: 16kHz
- 音频格式: 16-bit PCM Mono
- VAD 帧大小: 256 samples (16ms)
- 静音超时: 1秒
- 最小语音时长: 300ms

## 项目结构

```
android-demo/
├── app/
│   ├── src/main/
│   │   ├── cpp/
│   │   │   ├── CMakeLists.txt      # CMake 构建配置
│   │   │   ├── native-lib.cpp      # JNI 桥接代码
│   │   │   └── ten_vad.h           # TEN VAD 头文件
│   │   ├── java/com/example/tenvaddemo/
│   │   │   ├── MainActivity.kt     # 主界面
│   │   │   ├── TenVad.kt          # VAD 封装类
│   │   │   ├── AudioRecorder.kt   # 录音器 (带VAD)
│   │   │   └── AudioPlayer.kt     # 音频播放器
│   │   ├── jniLibs/
│   │   │   ├── arm64-v8a/libten_vad.so
│   │   │   └── armeabi-v7a/libten_vad.so
│   │   └── res/                    # 资源文件
│   └── build.gradle.kts
├── build.gradle.kts
└── settings.gradle.kts
```

## 使用说明

1. 使用 Android Studio 打开 `android-demo` 目录
2. 等待 Gradle 同步完成
3. 连接 Android 设备或启动模拟器
4. 点击 Run 运行应用
5. 授予麦克风权限
6. 点击 "Start" 按钮开始监听
7. 对着麦克风说话，说完后会自动播放录音

## 状态说明

- **绿色圆圈**: 监听中，等待语音
- **红色圆圈**: 检测到语音，正在录音
- **蓝色圆圈**: 正在播放录音

## 权限要求

- `RECORD_AUDIO`: 录音权限

## 依赖

- TEN VAD 库 (预编译 .so 文件已包含)
- AndroidX 库
- Kotlin Coroutines

## 注意事项

- 需要 Android 7.0 (API 24) 或更高版本
- 支持 arm64-v8a 和 armeabi-v7a 架构
- 需要真实设备或支持音频的模拟器测试

## 版本控制

本项目已初始化Git仓库，包含完整的提交历史。您可以使用以下命令查看项目历史：

```bash
git log
```

如需推送到远程仓库，请先添加远程仓库地址：

```bash
git remote add origin <your-repository-url>
git push -u origin master
```
