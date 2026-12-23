# FanCraftLobby 竖屏短片

八个镜头均由脚本构建。模型、界面和地图均为功能示意，未使用游戏录像或地图文件。内存数字来自 [1.0.0 Debian 验收记录](../../docs/38-正式发布与部署验收.md)，分别对应满载 30 分钟和全程的大厅进程 RSS 采样峰值。文案与分镜时间在 `film.py` 中，模型在 `scenes.py` 中。

## 生成预览和成片

在 Windows x64 的项目根目录运行。需要支持 C++17 的 MinGW、Python 3.12、Pillow、NumPy、带 libx264 的 FFmpeg，以及微软雅黑粗体、Arial Bold、DIN Next LT Pro Bold 和 Consolas Bold。按本机安装情况修改 `film.py` 顶部的字体文件名。

```powershell
New-Item -ItemType Directory -Force cache/douyin
g++ -std=c++17 -O3 -ffast-math -march=native -shared -static -o cache/douyin/render.dll works/douyin/render.cpp
python -B works/douyin/film.py
```

不传音轨时只生成封面和八格预览。原始配乐保留在本地缓存，没有随仓库分发。成片使用 48 kHz 双声道、120 BPM 的配乐，剪辑会复用约第 4 到 12 秒的乐段，并使用前 16.6 秒内的收尾。更换配乐时应同时检查 `movie()` 的剪辑点、增益和时间轴。

```powershell
python -B works/douyin/film.py cache/douyin/score.wav
ffprobe -hide_banner cache/douyin/FanCraftLobby.mp4
```

把示例中的 `score.wav` 换成本地音轨路径。输出位于 `cache/douyin/`，同名生成文件会被覆盖。视频为 1080 × 1920、30 fps、24 秒的 H.264 MP4，附 AAC 立体声。
