# 飞机大战 · AircraftWar2026

2026 秋季「软件构造实践」课程项目。我们把一款 Windows 平台的 Java 飞机大战搬到 Android 上，保留飞机、弹道和碰撞模型，重写触屏操控与画面绘制，并为原来的单机游戏加入了多人竞分和在线排行榜。

**[下载 Android 安装包](https://github.com/SilentSyntax-STAR/AircraftWar-Android/raw/refs/heads/main/AircraftWar2026.apk)** · [实验一至五](docs/course/LABS-1-5.md) · [版本记录](VERSION.md)

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="app/src/main/res/drawable-nodpi/home_keyart_night.png">
    <img src="app/src/main/res/drawable-nodpi/home_keyart_day.png" width="580" alt="游戏首页插画，一架蓝白战机飞过海岛上空">
  </picture>
</p>

## 玩一局

在 Android 11 或更高版本的设备上安装 **v1.10 调试版 APK**，选好战机与难度即可起飞。拖动手指控制战机，武器会自动开火。机库中的「疾风」移动最快，「烈焰」基础火力最高，「磐石」拥有最多初始生命值。

| 玩法 | 目标 |
| --- | --- |
| 经典生存 | 躲开弹幕，拾取补给，挑战不断变强的 Boss。 |
| 两分钟竞分 | 在 120 秒内尽可能多地击落敌机。 |
| Boss 挑战 | 连续击败 3 名 Boss。 |
| 无道具生存 | 在没有道具补给的战场上坚持作战。 |
| 关卡闯关 | 依次解锁 5 关，每关迎战 3 波敌机和 1 名 Boss。 |

单机成绩保存在设备上的 SQLite 数据库中，可按玩法和难度查看。联网竞分采用统一战机属性，每名玩家在自己的战场上作战，实时查看同房玩家的分数，由服务端统一结算名次。

## 从源码运行

使用 Android Studio 打开根目录，将 Gradle JDK 设为 **JDK 21**，安装 **Android SDK Platform 36** 与 **Build Tools 36.0.0**。项目使用 Java 17 编写，Gradle Wrapper 随源码提供。在 Windows PowerShell 中可执行以下命令。

```powershell
.\gradlew.bat assembleDebug
```

构建产物位于 `app/build/outputs/apk/debug/app-debug.apk`。也可以在 Android Studio 选择 API 30 或更高版本的模拟器或真机，直接运行 `app`。

### 开一间联机房

1. 在电脑安装 Node.js 22 或更高版本，从项目根目录启动服务。默认端口为 `8080`。

   ```sh
   cd server
   npm ci
   npm start
   ```

2. 两台设备打开「联网大厅」并连接同一台服务器。Android Studio 官方模拟器填 `http://10.0.2.2:8080`，真机与电脑连接同一局域网，填写电脑的局域网 IPv4 地址，例如 `http://192.168.1.10:8080`。
3. 一名玩家创建房间，另一名玩家输入六位房间号。全员准备后由房主开局。默认是双人不限时竞分，也可以设置最多 8 人及限时赛。
4. 结算后点击「上传本局成绩」，即可在在线排行榜按难度与玩法查到这场比赛的成绩。

## 软件构造实践

| 设计问题 | 工程中的做法 | 源码入口 |
| --- | --- | --- |
| 桌面游戏如何适配触屏和 Android 生命周期？ | 保留 Java 战斗逻辑，由 `SurfaceView` 接收触摸并在独立线程更新和绘制画面。 | [Game](app/src/main/java/edu/hitsz/application/Game.java) · [GameView](app/src/main/java/edu/hitsz/application/GameView.java) |
| 不同敌机如何生成？ | 用工厂方法封装创建过程，游戏循环在闯关模式下按关卡和波次扩展可生成的敌机类型。 | [EnemyFactory](app/src/main/java/edu/hitsz/aircraft/EnemyFactory.java) |
| 如何让同一架飞机切换射击方式？ | 用策略接口统一直射、散射和环射等弹道，各策略负责生成自己的子弹序列。 | [射击策略](app/src/main/java/edu/hitsz/strategy) |
| 一枚炸弹怎样影响多种对象？ | 炸弹把场上的有效敌机和可响应的敌弹注册为观察者，引爆时广播事件，由各对象处理效果。 | [BombProp](app/src/main/java/edu/hitsz/prop/BombProp.java) |
| 本地成绩与联网数据如何管理？ | 本地页面通过 DAO 访问成绩；联网客户端通过 HTTP 上传和查询成绩，通过 WebSocket 同步房间状态。 | [ScoreDao](app/src/main/java/edu/hitsz/application/ScoreDao.java) · [NetworkClient](app/src/main/java/edu/hitsz/application/NetworkClient.java) · [服务端](server/server.mjs) |

## 测试与课程材料

| 检查范围 | 运行方式 |
| --- | --- |
| Java 核心逻辑 | 设置 `JAVA_HOME` 后，在根目录运行 `.\test-core.ps1`（Windows）或 `bash test-core.sh`（macOS / Linux）。 |
| Android 单元测试与静态检查 | 在根目录运行 `.\gradlew.bat testDebugUnitTest lintDebug`。 |
| 联机服务与榜单 | 在 `server` 目录安装依赖后运行 `npm test`。 |

[小组任务书](docs/course/TASK-BOOK.md) · [Windows 到 Android 的迁移对照](docs/course/MIGRATION.md) · [实验验收与演示步骤](docs/course/LABS-1-5.md) · [AI 使用日志](docs/course/AI-LOG.md) · [美术资源说明](docs/ART-ASSETS.md) · [原 Gitee 仓库](https://gitee.com/gcgstar/ruanjiangouzaoshijian)
