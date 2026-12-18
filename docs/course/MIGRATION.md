# Windows 到 Android 迁移分析

原 Windows 代码来源为高呈歌，原工程已提供并核对。以下按原工程与当前 Android 代码建立对照，桌面侧细节及复用比例如下表。

| 模块 | 迁移策略及原因 | 当前 Android 实现 |
|---|---|---|
| 飞机、子弹、道具 | 位置、移动、伤害、碰撞等纯逻辑可复用；消除平台依赖 | `aircraft`、`bullet`、`prop`、`basic` |
| 设计模式 | 策略、工厂、观察者主要描述业务关系，可保留结构 | `strategy`、`observer`、各工厂类 |
| 游戏规则 | 难度、生成、计分、碰撞放在独立模型便于测试 | `application/Game.java`，当前不依赖 Android API |
| 程序入口与窗口 | 桌面窗口机制需要适配 Android 生命周期 | `MainActivity.java`、`GameActivity.java`、共享 `FlightActivity.java` 与 AndroidManifest |
| 图片加载与绘图 | 桌面 ImageIO/Graphics 不能直接作为 Android 绘图实现 | `GameView.java` 使用 BitmapFactory、Canvas 和 drawable 资源；ImageManager 提供模型尺寸等元信息 |
| 输入 | 鼠标输入替换为触屏输入与坐标映射 | `GameView.onTouchEvent` |
| 音频 | 桌面音频接口替换为 Android API | `AudioEngine.java` 使用 MediaPlayer 和 SoundPool |
| 存储 | 桌面路径改为应用私有目录，避免设备路径耦合 | ScoreDao 接口；ScoreStore 使用 SQLiteOpenHelper，FileScoreStore 保留文件实现，CareerStore 使用 AtomicFile |
| 网络扩展 | 新增房间状态管理、成绩 API 与异步回调 | NetworkClient、server/server.mjs、matches.mjs、boards.mjs |

## 2026 年 11 月 20 日课程差异修正

- GameView 实现 Runnable，在独立线程更新模型并绘制 Surface；主线程 Handler 派发界面回调。暂停、退出及 Surface 销毁时停止并等待线程结束。
- 菜单 MainActivity 使用显式 Intent 启动单机 GameActivity，传递难度、玩法、战机、关卡、昵称及音效开关。两者复用 FlightActivity 的已有页面与结算逻辑；联网仍在原房间所属 Activity 中运行，保持连接生命周期。
- 敌机子弹命中英雄的分支补齐命中音效。音频事件转交主线程，旧 Activity 释放资源不会解除新 Activity 的绑定。
- 实验四：排行榜采用 ListView、RankAdapter 和 ViewHolder 复用，行末删除后通知 Adapter 刷新。文件与 SQLite 共用 ScoreDao，SQLite 按条件查询、排序，以事务迁移旧成绩。
- 当前验证结果记录在 [AI 使用日志](AI-LOG.md)。

## 原代码补充确认

- [x] 原 Windows 工程已由高呈歌提供并确认来源。
- [x] 主入口、绘图、输入、音频模块的原类名与关键代码已核对。
- [x] 可复用类与适配类的前后对照已完成。
- [x] 各成员实际修改说明与对应 Git 提交已确认。
