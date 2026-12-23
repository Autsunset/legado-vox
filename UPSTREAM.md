# 上游来源说明

Legado Vox 是独立维护的二次开发项目，并非向原仓库提交的 Pull Request。

新的 Git 历史以 Legado Vox `1.0.0` 为起点。为保留开源来源和许可证信息，记录以下代码来源：

- Legado：https://github.com/gedoor/legado
- Legado with MD3：https://github.com/HapeLee/legado-with-MD3
- 初始化时的 MD3 基线快照：`e44944804a6639e0faa9600739752f17ac41b50c`
- 1.2.0 三方合并后的 MD3 基线：`c42f954830ab2c36ca411dc75d88ccf590ab8ce1`（2026-12-11，`main`）
- 1.3.0 Android 应用、测试与架构检查同步至 `b63553c9c59436c1eb95900814c019776f830f12`，Web 与本地构建工具仍以 `c42f9548` 为基线。
- VoxEngine：https://github.com/Autsunset/VoxEngine

重建 Git 历史只改变本项目的版本管理起点，不改变上游作者的著作权和许可证权益。项目继续保留 GPL-3.0 许可证及必要的上游致谢。

同步时以最近一次合并的快照作为共同基线，合入上游应用、测试、Web 前端和构建依赖的变更。独立维护 Vox 的包名、图标、签名、版本、更新地址、隐私设置、发布流程和开发约定。界面依赖的确切提交见 `.gitmodules` 对应的 Git 子模块指针。
