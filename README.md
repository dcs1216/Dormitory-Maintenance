# 宿舍報修系統

住民可在瀏覽器提出宿舍報修，管理員可查閱案件、要求補件、拒絕或受理立案。本專題的報修流程以受理立案（`PROCESSING`）為終點。

## 技術與部署

- **後端**為 Java 17，使用 JDK 內建的 `HttpServer`。
- **頁面**使用 HTML、CSS 和 JavaScript，支援上傳現場照片。
- **資料**儲存在本機案件檔，預設為 `data/repair-cases.bin`。
- **登入與登出**使用伺服器端工作階段，登出後原本的登入憑證即失效。

操作時，瀏覽器是用戶端，Java 程式是伺服器。兩者跑在同一台電腦，伺服器監聽 `127.0.0.1`，因此基本操作可在離線環境示範。

## 快速啟動（Windows PowerShell）

先安裝 JDK 17，並確認 PowerShell 能執行 `java -version` 和 `javac -version`。首次下載專案時執行：

```powershell
git clone https://github.com/dcs1216/Dormitory-Maintenance.git
Set-Location Dormitory-Maintenance
```

在含有 `src` 資料夾的專案根目錄開啟 PowerShell，貼上以下指令設定示範帳號、編譯並啟動系統。

```powershell
$env:DM_USERS = @'
1|resident|測試住民|resident@example.test|DemoResident123!
2|manager|測試管理員|manager@example.test|DemoManager123!
'@

$env:DM_LOCATIONS = @'
room|A101
common|交誼廳
'@

javac --add-modules jdk.httpserver -encoding UTF-8 -d out (Get-ChildItem .\src\*.java).FullName
if ($LASTEXITCODE -eq 0) {
    java --add-modules jdk.httpserver -cp out DormitoryMaintenanceSystem
}
```

終端機顯示網址後，開啟 [宿舍報修系統](http://127.0.0.1:8080/)。操作期間保持 PowerShell 開啟，結束時按 `Ctrl+C`。

## 測試帳號與操作

| 身分 | Email | 密碼 |
| --- | --- | --- |
| 住民 | `resident@example.test` | `DemoResident123!` |
| 管理員 | `manager@example.test` | `DemoManager123!` |

1. 以住民登入，在「查詢報修紀錄」頁按「新增報修」。選擇位置，填寫報修項目與問題描述，需要時可附上照片。
2. 送出後確認畫面顯示案件編號、送出時間與「已提交（Submitted）」。記下案件編號，再按右上角的「登出」。
3. 以管理員登入，開啟同一筆案件，按「受理」。案件應顯示「處理中（Processing）」。
4. 登出後可再次以住民登入，查詢該筆案件的狀態與處理紀錄。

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

| 環境變數 | 用途 | 預設值 |
| --- | --- | --- |
| `DM_USERS` | 帳號清單。每行格式為 `ID\|角色\|姓名\|Email\|密碼`，角色為 `resident` 或 `manager`。 | 必填 |
| `DM_LOCATIONS` | 位置清單。每行使用 `room\|寢室名稱` 或 `common\|公共空間名稱`。 | 必填 |
| `DM_PORT` | 本機網站連接埠。 | `8080` |
| `DM_CASES` | 案件資料檔路徑。 | `data/repair-cases.bin` |
| `DM_SMTP_PORT` | 本機 SMTP 轉送服務的連接埠。 | `1025` |
| `DM_SMTP_FROM` | 電子郵件寄件人地址。 | `repair@example.test` |

要驗證通知，請在同一台電腦啟動監聽 `127.0.0.1:1025` 的 SMTP 測試服務。新案與補件通知送給管理員，狀態更新通知送給通報住民。SMTP 服務未啟動時，仍可完成報修與審查。寄送失敗會留下紀錄，系統會定期重試。

重新啟動後可查閱已儲存的案件。沿用既有案件檔時，請保留案件關聯的帳號 ID 與位置名稱。
