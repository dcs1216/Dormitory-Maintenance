# 宿舍報修系統

住民可在瀏覽器提出宿舍報修，管理員可查閱案件、要求補件、拒絕或受理立案。本專題的報修流程以受理立案（`PROCESSING`）為終點。

## 技術與部署

- **後端**為 Java 17，使用 JDK 內建的 `HttpServer`。
- **頁面**使用 HTML、CSS 和 JavaScript，支援上傳現場照片。
- **資料**儲存在本機案件檔，預設為 `data/repair-cases.bin`。
- **登入與登出**使用伺服器端工作階段，登出後原本的登入憑證即失效。

操作時，瀏覽器是用戶端，Java 程式是伺服器。兩者跑在同一台電腦，伺服器監聽 `127.0.0.1`，因此基本操作可在離線環境示範。

## 快速啟動（Windows PowerShell）

先安裝 JDK 17，並確認 PowerShell 能執行 `java -version` 和 `javac -version`。

首次下載專案時執行：

```powershell
git clone https://github.com/dcs1216/Dormitory-Maintenance.git
Set-Location Dormitory-Maintenance
```

在專案根目錄的 PowerShell 執行以下指令。啟動腳本會載入示範帳號與報修位置、編譯並啟動系統。

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\start-demo.ps1
```

終端機顯示網址後，開啟 http://127.0.0.1:8080/ 。操作期間保持 PowerShell 開啟，結束時按 `Ctrl+C`。

## 快速啟動（macOS／Linux）

先安裝 Git、JDK 17 與 PowerShell 7。確認終端機可執行 `java -version`、`javac -version` 和 `pwsh --version`。[PowerShell 安裝說明](https://learn.microsoft.com/en-us/powershell/scripting/install/installing-powershell)

首次下載專案時，在終端機執行以下指令。

```bash
git clone https://github.com/dcs1216/Dormitory-Maintenance.git
cd Dormitory-Maintenance
```

在專案根目錄執行同一支啟動腳本，載入示範帳號與報修位置，並編譯及啟動系統。

```bash
pwsh -NoProfile -File ./start-demo.ps1
```

終端機顯示網址後，開啟 http://127.0.0.1:8080/ 。操作期間請保持終端機開啟，結束時按 `Ctrl+C`。

## 測試帳號與操作

| 身分 | Email | 密碼 |
| --- | --- | --- |
| 住民 A | `resident1@example.test` | `DemoResident123!` |
| 住民 B | `resident2@example.test` | `DemoResident123!` |
| 住民 C | `resident3@example.test` | `DemoResident123!` |
| 管理員 A | `manager1@example.test` | `DemoManager123!` |
| 管理員 B | `manager2@example.test` | `DemoManager123!` |

1. 以住民登入，在「查詢報修紀錄」頁按「新增報修」。選擇位置，填寫報修項目與問題描述，需要時可附上照片。
2. 送出後確認畫面顯示案件編號、送出時間與「已提交（Submitted）」。記下案件編號，再按右上角的「登出」。
3. 以管理員登入，開啟同一筆案件，按「受理」。案件應顯示「處理中（Processing）」。
4. 登出後可再次以住民登入，查詢該筆案件的狀態與處理紀錄。

驗證案件可見範圍時，可用住民 A 分別提交寢室與公共空間的報修，再以住民 B 或 C 登入查詢。其他住民的清單只會顯示 A 的那筆公共空間報修。

## 報修規則與實作範圍

| 狀態 | 對應情境 |
| --- | --- |
| `SUBMITTED` | 住民送出完整申請後建立案件。 |
| `AWAITING_SUPPLEMENT` | 管理員要求補件。住民提交補件後維持此狀態，等待管理員審查。 |
| `PROCESSING` | 管理員直接受理，或確認補件合格後受理。 |
| `REJECTED` | 非修繕範圍、重複通報、補件不合格，或滿七天未補件。 |
| `CANCELLED` | 住民確認取消本人處於已提交或待補件的案件。 |

已登入住民可查看公共空間案件。非通報人只會看到案件編號、位置、報修項目與狀態。寢室案件由通報人與管理員查看。

## 設定與電子郵件

示範啟動腳本已設定 `DM_USERS` 和 `DM_LOCATIONS`。

| 環境變數 | 用途 | 預設值 |
| --- | --- | --- |
| `DM_USERS` | 帳號清單。每行格式為 `ID\|角色\|姓名\|Email\|密碼`，角色為 `resident` 或 `manager`。 | 必填 |
| `DM_LOCATIONS` | 位置清單。每行使用 `room\|寢室名稱` 或 `common\|公共空間名稱`。 | 必填 |
| `DM_PORT` | 本機網站連接埠。 | `8080` |
| `DM_CASES` | 案件資料檔路徑。 | `data/repair-cases.bin` |
| `DM_SMTP_PORT` | 本機 SMTP 轉送服務的連接埠。 | `1025` |
| `DM_SMTP_FROM` | 電子郵件寄件人地址。 | `repair@example.test` |

要驗證通知，請在同一台電腦啟動監聽 `127.0.0.1:1025` 的 SMTP 測試服務。新案通知送給 `DM_USERS` 中第一位管理員，補件送出通知送給提出補件要求的管理員，狀態更新通知送給通報住民。SMTP 服務未啟動時，仍可完成報修與審查。寄送失敗會留下紀錄，系統會定期重試。

重新啟動後可查閱已儲存的案件。沿用既有案件檔時，請保留案件關聯的帳號 ID 與位置名稱。

### 用 Mailpit 測試通知（Windows）

Mailpit 會在本機接收測試郵件。操作時可直接使用上方的示範帳號。

1. 從 [Mailpit 下載頁](https://github.com/axllent/mailpit/releases/latest) 下載 Windows 版並解壓縮。在 `mailpit.exe` 所在的資料夾開啟 PowerShell，執行下列指令，並保持視窗開啟。

   ```powershell
   .\mailpit.exe --listen 127.0.0.1:8025 --smtp 127.0.0.1:1025
   ```

2. 另開一個 PowerShell 視窗，依上方的快速啟動步驟啟動報修系統。在瀏覽器開啟 [Mailpit 收件匣](http://127.0.0.1:8025/)。
3. 以住民 A（`resident1@example.test`）登入並送出一筆報修。確認 Mailpit 收到寄給管理員 A（`manager1@example.test`）的「新報修案件」通知，並核對案件編號。
4. 登出後，以管理員 A 登入並受理同一筆案件。確認 Mailpit 收到寄給住民 A 的「狀態更新」通知，信內應有相同的案件編號和 `PROCESSING（已受理）`。
