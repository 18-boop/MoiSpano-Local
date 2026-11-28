# MoiSpano 本地登录账户方案（MuMu 模拟器）

- 日期：2026-11-21
- 设备：MuMu 模拟器 12（Android 12 / x86_64，`adb root` 可用，display 动态分配）
- 样本：`com.deepai.moispano` v1.2.2（未修改 APK、未重签名、未动 360 壳）
- 脚本：`mumu_local_login.py`

---

## 1. 结论

已经跑通一条**真实登录链路**：在模拟器登录页输入任意手机号 + 密码，点"登录"，App 会把请求发到本地伪造后端，拿到标准 `{"code":1,...}` 响应，自己执行 `LoginModel.onNext → UserCache.initByLogin` 写入登录态，然后正常进入 `ShooterActivity` 拍摄。

- 登录态落在 `/data/data/com.deepai.moispano/shared_prefs/user.xml`，`K_UUID=local-token-0001`。
- 全程**没有修改客户端**，也没有伪造第三方账号（微信/QQ/微博登录未涉及）。
- 只影响 `api/oss/h5.moispano.com` 三个域名，模拟器里其它 App 的流量不受影响。

---

## 2. 为什么不能直接改包

360 加固把 `SplashActivity.onCreate` 等 40 个方法做了抽取，方法体在 native 里运行时还原；脱壳出来的 dex 只是桩，重打包必闪退（本目录 `07_测试与工作区/work/deadend_rebuild/` 有留档）。所以走"不动包、只动运行环境"的路线。

---

## 3. 原理链路

```
App: POST http://api.moispano.com/api/user/login
  │  （域名本来已无 A 记录）
  ├─① 设备 hosts：api.moispano.com → 127.0.0.1
  │     （/system 只读，用 mount -o bind 把 /data/local/tmp/moispano_hosts 挂上去）
  ├─② iptables：目的 127.0.0.1:80 → REDIRECT 8080
  ├─③ adb reverse：设备 8080 → Windows 本机 8080
  └─④ 本机脚本返回：
        {"code":1,"data":{token,tokenLogId,rongCloudToken,cellPhone,createTime,
                          user:{userId:"10001",userName:"本地账户",...}}}
              ↓
        LoginModel.onNext → UserCache.initByLogin(...) → SharedPreferences
              ↓
        LoginActivity.loginSuccess → finish() → 快门 → ShooterActivity
```

关键点：`ErrorTransformer` 只认 `code == 1`，`LoginModel.onNext` 不校验 token 真伪，直接把响应字段写进 SP —— 这是能在本地"登录成功"的根本原因。

---

## 4. 使用方法

```powershell
cd E:\AI_Workspace\11_摩派MoiSpano去登录

python mumu_local_login.py            # 一键：环境 + 自动登录 + 拉起 App（默认手机号 13800000000 / 密码 123456）
python mumu_local_login.py --manual   # 只装环境，自己在模拟器登录页输入
python mumu_local_login.py --serve    # 只跑本地后端（保持"作品/消息"等接口可用）
python mumu_local_login.py --status   # 查看 hosts/iptables/reverse/登录态
python mumu_local_login.py --revert   # 撤销 hosts/iptables/reverse（登录态保留）
python mumu_local_login.py --logout   # 删除本地登录态，回到未登录
```

自定义账号：`--phone 13900000000 --password abc123`（手机号需满足 App 的 11 位校验，密码非空即可）。

脚本会自动：`adb connect 16384 → adb root → 安装 APK（若缺）→ bind hosts → 加 iptables → adb reverse → 起后端 → 拉起登录页 → 解析控件坐标 → 填表提交 → 等 SP 出现 K_UUID → 重新拉起 App`。

---

## 5. 已验证记录

| 步骤 | 结果 |
|---|---|
| 冷启动 → 隐私弹窗 | 可跳过（`paipai360/isfirst=false`） |
| 未登录点快门 | 进入 `LoginActivity` |
| 输入 13800000000 / 123456 | App 发出 `{"passwordMd5":"e10adc39...","cellPhone":"13800000000"}` |
| 后端响应 | `code:1`，随后 App 用 `userId=10001` 调 `getMsgCounts` |
| SP 写入 | `K_UUID=local-token-0001`、`K_USERNAME=本地账户`、`K_USERID=10001` |
| 再点快门 | 直接进入 `ShooterActivity`（不再要求登录） |

证据截图：`05_本地登录/截图/mumu_08_login.png`（登录页）、`mumu_17_filled4.png`（填表）、`mumu_20_final_shooter.png`（拍摄页）。

---

## 6. 坑位与注意

1. **display id 会变**：MuMu 每次拉起 App 会分配新的虚拟 display（实测 2 → 5 → 7 → 8）。`adb shell input` 默认注入 display 0，必须 `input -d <当前id> tap ...`，脚本每次动态读取。
2. **adb server 重启会断 reverse**：多个 adb 版本（MuMu 自带 + 项目里的 platform-tools）会互相重启 server。断了就重跑脚本。
3. **`/system` 只读**：hosts 不能直接写，只能 `mount -o bind`；重启模拟器即失效，重跑脚本即可。
4. **iptables 用不了 `-m owner`**：MuMu 的 legacy iptables 不支持按 UID 匹配，因此按"目标 127.0.0.1:80"重定向。由于只有被 hosts 劫持的三个域名会指向 127.0.0.1，实际影响面仍然很小。
5. **不要开全局代理**：早期用 `settings put global http_proxy` 也能跑通，但会影响模拟器里其它 App（HTTPS 需要 CONNECT 隧道）；最终改为 hosts+iptables 的定向方案。脚本会主动把 `http_proxy` 置空。
6. **登录态可持久**：脚本退出、模拟器重启都不影响登录；`--logout` 才会清除。
7. **联网功能依旧不可用**：作品/消息/评论/上传这些接口脚本只返回空数据或"离线模式"，相机、云台、拼接全部是本地逻辑，不受影响。

---

## 7. 与"直接写 SP"方案对比

| | 本地登录后端（本方案） | root 直写 user.xml（`apply_offline_login.py`） |
|---|---|---|
| 用户体验 | 真的走登录页、输账号密码 | 无登录过程，启动即已登录 |
| 依赖 | root + adb + 脚本常驻 | 仅 root（一次性） |
| 是否经过 App 原生代码 | 是（`LoginModel`/`UserCache` 真实执行） | 否，绕过整个登录逻辑 |
| 退出登录后恢复 | 重跑脚本再登录一次 | 重跑脚本写文件 |
| 适用 | 想保留"登录"交互、验证联调 | 只想快速进相机 |

两种方式产出的 SP 结构一致，可混用。
