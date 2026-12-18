# 图像与图标

- `app/src/main/res/drawable-nodpi/home_keyart.png`：本次使用内置图像生成工具制作的首页插画，1536×1024。已打包进 Android 资源，运行时无需联网下载。解码时使用半分辨率，降低页面内存占用。
- `app/src/main/res/drawable-nodpi/hangar_fighter.png`、`hangar_speed.png`、`hangar_defense.png`：烈焰、疾风、磐石的透明俯视战机素材，供机库与战斗共用。战斗绘制按原始宽高比适配 100×83 的逻辑区域。
- `bg.jpg` 至 `bg5.jpg`、`hero.png`、敌机、子弹与道具图片：来自用户提供的原工程，原文件保留。
- 按钮、卡片、机库网格和线性小图标：Android Drawable / Canvas 原生绘制，跟随控件尺寸缩放。

首页插画的生成提示词如下，便于后续保持风格一致：

> Use case: stylized-concept. Asset type: actual background illustration for the home hero card of an existing vertical Android airplane arcade game. Generate a polished landscape 1536 by 1024 game key art, with NO text, no UI, no logo, no watermark, no frame. Scene: high above an archipelago and soft clouds at late afternoon, a blue and white small sci-fi fighter with a golden cockpit, swept blue wings and twin pale cyan engine trails, matching the friendly colorful low-poly arcade airplane genre. Dramatic three-quarter view from above, airplane facing toward the upper right, the main aircraft occupies the right half of the composition. A tiny distant island below gives scale. Rich deep navy and teal sky blending into peach clouds on the far right, subtle orange sunlight on the aircraft, tactile hand-painted 3D-style game illustration with clean readable large shapes. The left 40 percent and bottom quarter are quiet deep dark blue negative space so real Android text can be overlaid later; keep detail and highlights predominantly on the right. Not photorealistic, no battles or fireballs, no pilots or human figures. Beautiful premium indie arcade game art.


俯视战机素材提示词：

> Use case: stylized-concept. Asset type: high-resolution transparent cutout used as a native Android arcade airplane game's hangar preview. Primary request: a single attractive blue and white small futuristic fighter plane, viewed exactly from directly above, nose pointing straight UP. Golden yellow canopy, rich cobalt blue swept wings with white panels, compact powerful twin engines, small warm orange exhaust at the rear. Friendly premium arcade game aesthetic, clean hand-painted 3D game render, sharp readable large shapes and soft illustrated highlights. The plane's silhouette is wider than tall, width to height around 1.2:1, placed centered on a genuinely transparent square canvas with transparent padding on every side. Entire plane including both wingtips and exhaust must be visible. Symmetrical top-down orthographic view, no floor, no scene, no shadow outside the plane, no UI, no lettering, no text, no watermark, no badge, no frame, no extra vehicles or objects. Suitable to show at 280 physical pixels wide without blur.


## 1.8 战机造型

疾风与磐石使用内置图像生成工具分别生成，保留透明通道，并将长边缩至 512 像素。共同提示词及各机体描述如下。

> Asset for an Android arcade airplane game. One single top-down spaceship sprite cutout. Nose points exactly vertically up, overhead orthographic, centered entire ship with small margins, symmetrical, clear silhouette that reads at 100 px. Polished painted science-fiction game concept art, crisp geometry, gunmetal panel bevels and subtle highlights, restrained saturated accents, no scenery, no cast shadow, no glow beyond silhouette, no exhaust trails, no text, no logo. Fully transparent background.

- 疾风：a slim needle-nosed turquoise and pearl silver interceptor, long nose, narrow swept-back wings, two bright cyan rear engines.
- 磐石：a heavy graphite and soft violet armored blockade fighter, broad blunt angular wings, thick fuselage, three recessed violet thrusters.

## 1.6 昼夜插画

新增 `home_keyart_day.png` 与 `home_keyart_night.png`，均使用内置图像编辑工具，以原 `home_keyart.png` 为参考生成。两张图片与透明战机素材均随安装包离线提供。原日落插画文件保留。

白天版编辑提示词：

> Edit this exact airplane game illustration into its DAYTIME variant. Preserve the exact blue-and-white fighter aircraft design, shape, camera angle, position on the RIGHT, golden cockpit, twin cyan engine trails, island shapes, composition and landscape aspect ratio. Change only time of day, sky, lighting and atmosphere: bright clear late-morning blue sky, soft white fluffy clouds, sunlit turquoise water and fresh green islands. Left 40 percent should be calm very pale airy sky blue, uncluttered enough for dark blue Android interface text to be overlaid later. Keep the aircraft predominantly on the right, retain clean polished hand-painted 3D arcade game style. Bright welcoming daylight, soft natural highlights, no orange sunset, no black night shadows. No text, no letters, no logos, no UI, no frame, no watermark.

夜晚版编辑提示词：

> Edit this exact airplane game illustration into its NIGHTTIME variant. Preserve the exact blue-and-white fighter aircraft design, shape, camera angle, position on the RIGHT, golden cockpit, twin cyan engine trails, island shapes, composition and landscape aspect ratio. Change only time of day, sky, lighting and atmosphere: beautiful deep midnight blue sky with a few small stars, soft moonlit navy and indigo clouds, quiet dark teal ocean and islands, subtle cool moonlight rim on blue-and-white wings, amber cockpit glow and vivid cyan twin engine trails. Left 40 percent must stay uncluttered deep navy negative space for white Android interface text. No sun or sunset, no orange sky; elegant calm night rather than dark unreadable or dramatic battle. Preserve premium polished hand-painted 3D arcade game rendering. No text, no letters, no logos, no UI, no frame, no watermark.
