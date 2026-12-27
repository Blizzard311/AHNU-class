# AHNU-class 正式签名与发布

正式包名为 `io.github.blizzard311.kexu.mobile`。0.6.6 的 `versionCode` 为 14。旧用户能否保留数据覆盖安装，取决于签名证书及应用 ID 是否与已安装版本一致。

## 使用原有的 GitHub Actions 密钥

1. 从仓库的 [Actions 密钥设置](https://github.com/Blizzard311/AHNU-class/settings/secrets/actions)核对名称即可。已有同名密钥可以直接沿用。不要把密钥、密码或密钥库的 Base64 字符串写进源码、日志、评论或聊天。
2. 打开 [Sign and release AHNU-class](https://github.com/Blizzard311/AHNU-class/actions/workflows/release.yml)，选择 **Run workflow** 和 **main**。默认只构建、测试、签名并核验证书。先检查日志中的通过状态，签名文件仅留在临时运行器。
3. 发布时勾选「签名及证书校验通过后发布正式版本」。流程创建草稿，上传 `AHNU-class.apk`，核对 GitHub 返回的文件大小和 SHA-256。通过后才公开为最新正式版，再确认应用能识别标签、下载地址和摘要。已公开的同名版本不会被覆盖。
4. 如果密钥使用其他名字，只需在工作流的签名步骤里调整对应的 `secrets.名称` 引用。密钥库只有一把私钥时可省略别名，密钥密码与库密码相同时可省略密钥密码。Actions 只能在工作流中使用已保存的值，页面无法重新显示明文。

已在本机登录有权限的 GitHub 账号时，也可用以下命令只查看仓库密钥名称。

```bash
gh secret list --repo Blizzard311/AHNU-class --json name --jq '.[].name'
```

| 输入 | 建议的仓库 Secret | 常用的已有名称示例 |
| --- | --- | --- |
| Base64 编码的原签名文件 | `KEYSTORE_BASE64` | `ANDROID_KEYSTORE_BASE64`、`KEXU_KEYSTORE_BASE64`、`SIGNING_KEY` |
| 密钥库密码 | `KEYSTORE_PASSWORD` | `ANDROID_KEYSTORE_PASSWORD`、`KEXU_KEYSTORE_PASSWORD`、`STORE_PASSWORD` |
| 私钥别名 | `KEY_ALIAS` | `ANDROID_KEY_ALIAS`、`KEXU_KEY_ALIAS`、`ALIAS` |
| 私钥密码 | `KEY_PASSWORD` | `ANDROID_KEY_PASSWORD`、`KEXU_KEY_PASSWORD`、`SIGNING_KEY_PASSWORD` |

0.5.0、0.5.1、0.6.0 记录的签名证书 SHA-256 为 `775d9470f0e06fc197ea0516764bd5d0d04e7cdb28bd6ccadde62a066ad75810`。签名脚本会拒绝不同证书、不同包名和调试包。证书指纹只能核对身份，不能恢复原私钥。

## 找回旧版签名文件后

在生成旧版 APK 时使用的电脑或此前的下载记录里查找原来的 `.jks`、`.keystore` 或 `.p12`。用 `keytool -list -v -keystore 文件路径` 在本机输入密钥库密码，核对私钥条目的证书指纹。只应使用与上面记录相同的旧签名。请保留离线备份。

如果仓库还没有签名文件，且当前电脑上的 GitHub CLI 已登录仓库管理员账号，可在 Windows PowerShell 中将下面的路径替换为已核对的原文件路径。命令会直接把 Base64 交给本仓库的 Actions 密钥库。请先核对仓库名称和现有密钥，避免覆盖已有配置。

```powershell
$store = Read-Host "原签名文件的完整路径"
[Convert]::ToBase64String([IO.File]::ReadAllBytes($store)) | gh secret set KEYSTORE_BASE64 --repo Blizzard311/AHNU-class
gh secret set KEYSTORE_PASSWORD --repo Blizzard311/AHNU-class
```

如需单独指定别名或密钥密码，可在仓库的 Actions 密钥设置中添加 `KEY_ALIAS` 和 `KEY_PASSWORD`。无需在聊天里发送任何密钥或密码。

## 在可信电脑上签名

已在本地签过 0.6.5 的电脑可以继续使用同一密钥库。只需把本次构建的 `app-release-unsigned.apk` 送到那台电脑。核对文件的 SHA-256 后，使用 Android SDK Build Tools 34.0.0 的 `apksigner`。也可以在存有 `apksigner.jar` 的目录中运行下面的命令，替换密钥库路径。签名工具会在本地询问密码。密钥库有多把私钥时，需在 `--out` 之前加上 `--ks-key-alias` 和原别名。

```bash
java -jar apksigner.jar sign --ks "原签名文件路径" --out AHNU-class.apk app-release-unsigned.apk
java -jar apksigner.jar verify --verbose --print-certs AHNU-class.apk
```

核对证书指纹后只需交回 `AHNU-class.apk`。请勿传输签名密钥库、口令或任何私钥。已签名 APK 可以分发给用户，不能用来给之后的版本签名。

收到本地签名包后，在保留本次原始构建的工作区执行下列命令。需要 Android Build Tools 34.0.0 和 Python 3.8 以上。它会检查原签名、包名、对齐、正式包标志和版本，并比对两个 APK 的文件清单及逐项内容。仅允许增加或改变签名元数据。通过后得到 `build/release/AHNU-class.apk`。

```bash
bash tools/sign-release.sh --verify-signed /path/to/AHNU-class.apk
```

### 在项目目录直接签名

在项目根目录，用 JDK 17 或 21，安装 SDK Platform 35、Build Tools 34.0.0 和 Python 3.8 以上。为当前 Bash 进程设置 `ANDROID_HOME`、`KEYSTORE_PATH` 与 `KEYSTORE_PASSWORD`，需要时再设 `KEY_ALIAS`、`KEY_PASSWORD`。密钥库应放在仓库外，密码可用 `read -rs` 从终端读入并导出，避免写入命令历史。

```bash
./gradlew :app:assembleRelease :app:testReleaseUnitTest :app:lintRelease
bash tools/sign-release.sh
```

成功后文件位于 `build/release/AHNU-class.apk`。首次升级的旧用户需手动打开该文件并选「更新」。不要卸载旧版，也不能将开发版或 unsigned 包放入正式发布页。

## 发布已核验的本地安装包

在保留原始未签名构建的同一工作区操作。确认当前提交已经推送至 `main`，发行说明对应当前版本。以下命令会用已授权的 GitHub CLI 账号**公开发布**，需要 Bash、jq、unzip 和 GNU Coreutils。

```bash
GITHUB_REPOSITORY=Blizzard311/AHNU-class GITHUB_REF=refs/heads/main \
  GITHUB_SHA="$(git rev-parse HEAD)" VERSION=0.6.6 bash tools/publish-release.sh
```

脚本再次核验签名及安装包内容，核对版本、APK 里的提交号和 GitHub 上的主分支。上传到草稿的文件与本地大小和摘要一致后才会公开。

## 下次更新

- 递增 `app/build.gradle` 的版本号与版本代码。添加对应的 `releases/版本号.md`，标签使用 `v主版本.次版本.修订号`。保持仓库、附件名及公开访问地址一致。
- 按[验收记录](QA-STATUS.md)核对合成课表、手机日历、手动提醒、系统时钟与更新流程。检查手机未登录 GitHub 时能否连接公开接口，取消下载后无安装提示，拒绝安装权限后能再次尝试。
- 若留下未发布草稿，请先核对提交、附件与摘要。脚本只会继续同一提交且附件完全一致或尚无附件的草稿。
