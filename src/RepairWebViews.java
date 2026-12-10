import java.util.List;
import java.util.Map;

final class RepairWebViews {
    private RepairWebViews() {}

    static String login(String error) {
        String notice = error.isEmpty() ? "" : "<p role='alert' class='error'>" + escape(error) + "</p>";
        return page("登入", """
                <h1>登入</h1>%s
                <form method='post' action='/login'>
                    <label>Email<input name='email' type='email' autocomplete='username' required></label>
                    <label>密碼<input name='password' type='password' autocomplete='current-password' required></label>
                    <button>登入</button>
                </form>
                """.formatted(notice), null);
    }

    static String caseList(User user, List<RepairCase> cases, String csrf) {
        StringBuilder body = new StringBuilder("<h1>查詢報修紀錄</h1>");
        if (user instanceof Resident) {
            body.append("<p><a class='button' href='/new'>新增報修</a></p>");
        }
        if (cases.isEmpty()) {
            return page("查詢報修紀錄", body.append("<p>目前沒有可查看的報修案件。</p>").toString(), csrf);
        }
        body.append("""
                <div class='table-wrap'><table>
                    <thead><tr><th>案件編號</th><th>位置</th><th>報修項目</th><th>狀態</th></tr></thead><tbody>
                """);
        for (RepairCase repairCase : cases) {
            Map<String, Object> summary = repairCase.publicSummary();
            body.append("<tr><td><a href='/case?id=").append(repairCase.getCaseId()).append("'>#")
                    .append(repairCase.getCaseId()).append("</a></td>")
                    .append(cell(summary.get("location"))).append(cell(summary.get("repairItem")))
                    .append(cell(statusText(repairCase.getStatus()))).append("</tr>");
        }
        return page("查詢報修紀錄", body.append("</tbody></table></div>").toString(), csrf);
    }

    static String newCase(String csrf, RepairLocations locations) {
        return page("新增報修", """
                <p><a href='/'>查詢報修紀錄</a></p>
                <h1>新增報修</h1>
                <p id='form-error' role='alert' class='error' hidden></p>
                <form id='repair-form' method='post' action='/new'>
                    <input type='hidden' name='csrf' value='%s'>
                    <label>位置（寢室或公共空間）
                        <select name='location' required><option value=''>請選擇位置</option>
                            %s
                        </select>
                    </label>
                    <label>報修項目<input name='repairItem' maxlength='200' required></label>
                    <label>問題描述<textarea name='description' rows='4' maxlength='4000' required></textarea></label>
                    <label>照片（選填）<input type='file' accept='image/*' multiple id='photos'></label>
                    <button id='send-repair' disabled>送出</button>
                    <noscript><p>請開啟 JavaScript 後送出報修表單。</p></noscript>
                </form>
                <script src='/form.js' defer></script>
                """.formatted(escape(csrf), locationOptions(locations, false) + locationOptions(locations, true)), csrf);
    }

    private static String locationOptions(RepairLocations locations, boolean publicArea) {
        StringBuilder options = new StringBuilder();
        locations.entries().forEach((location, isPublic) -> {
            if (isPublic == publicArea) {
                options.append("<option value='").append(escape(location)).append("'>")
                        .append(escape(location)).append("</option>");
            }
        });
        if (options.isEmpty()) {
            return "";
        }
        return "<optgroup label='" + (publicArea ? "公共空間" : "寢室") + "'>" + options + "</optgroup>";
    }

    static String caseDetail(RepairCase repairCase, Map<String, Object> details, boolean full,
                             boolean manager, boolean canReview, String csrf) {
        long id = repairCase.getCaseId();
        RepairStatus status = repairCase.getStatus();
        StringBuilder body = new StringBuilder("<p><a href='/'>查詢報修紀錄</a></p><h1>報修案件 #")
                .append(id).append("</h1><dl>")
                .append(term("位置", details.get("location")))
                .append(term("報修項目", details.get("repairItem")))
                .append(term("狀態", statusText(status)));
        if (!full) {
            return page("報修案件", body.append("</dl>").toString(), csrf);
        }

        body.append(term("位置類型", Boolean.TRUE.equals(details.get("isPublic")) ? "公共空間" : "寢室"))
                .append(term("送出時間", details.get("submissionTime")))
                .append(term("更新時間", details.get("statusUpdateTime")))
                .append(term("問題描述", details.get("description")));
        if (manager && details.get("reporter") instanceof Map<?, ?> reporter) {
            body.append(term("通報人", reporter.get("name") + "（" + reporter.get("email") + "）"));
        }
        if (details.get("duplicateCaseId") != null) {
            body.append(term("既有案件編號", details.get("duplicateCaseId")));
        }
        if (manager && status == RepairStatus.PROCESSING) {
            body.append(term("受理通知", repairCase.statusNotificationSent() ? "已寄出給通報住民" : "等待重寄"));
        }
        if (details.get("photos") instanceof List<?> photos && !photos.isEmpty()) {
            body.append("<div><dt>照片</dt><dd>");
            for (int index = 1; index <= photos.size(); index++) {
                body.append("<a class='photo' href='/photo?id=").append(id).append("&amp;index=").append(index)
                        .append("'>下載照片 ").append(index).append("</a>");
            }
            body.append("</dd></div>");
        }
        body.append("</dl>");
        SupplementaryInformation supplement = repairCase.getSupplementaryInformation();
        body.append(processingNotes((String) details.get("processingNotes"), supplement));

        if (manager && canReview) {
            body.append(managerActions(id, csrf, status, supplement));
        } else if (!manager && (status == RepairStatus.SUBMITTED || status == RepairStatus.AWAITING_SUPPLEMENT)) {
            body.append(residentActions(id, csrf, status, supplement));
        }
        body.append(history(repairCase.getStatusChangeHistory()));
        return page("報修案件", body.toString(), csrf);
    }

    private static String processingNotes(String reason, SupplementaryInformation supplement) {
        if (CaseStore.blank(reason) && supplement == null) {
            return "";
        }
        StringBuilder notes = new StringBuilder("<h2>處理備註</h2><dl>");
        if (!CaseStore.blank(reason) && (supplement == null || !reason.equals(supplement.requiredInformation()))) {
            notes.append(term("狀態變更備註", reason));
        }
        if (supplement != null) {
            notes.append(term("需補充的資料", supplement.requiredInformation()))
                    .append(term("要求補件時間", supplement.requestTime()))
                    .append(term("補件期限", supplement.getDeadline()));
            if (supplement.hasSubmission()) {
                notes.append(term("已提交的補件", supplement.submittedInformation()))
                        .append(term("補件送出時間", supplement.submissionTime()));
            }
        }
        return notes.append("</dl>").toString();
    }

    private static String history(List<StatusChangeRecord> records) {
        StringBuilder body = new StringBuilder("""
                <h2>狀態紀錄</h2><div class='table-wrap'><table>
                <thead><tr><th>原狀態</th><th>新狀態</th><th>操作者</th><th>時間</th><th>原因</th></tr></thead><tbody>
                """);
        for (StatusChangeRecord record : records) {
            Map<String, Object> change = record.getChangeInformation();
            body.append("<tr>").append(cell(statusText((RepairStatus) change.get("oldStatus"))))
                    .append(cell(statusText((RepairStatus) change.get("newStatus"))))
                    .append(cell(change.get("operator"))).append(cell(change.get("changeTime")))
                    .append(cell(record.getChangeReason())).append("</tr>");
        }
        return body.append("</tbody></table></div>").toString();
    }

    private static String managerActions(long id, String csrf, RepairStatus status, SupplementaryInformation supplement) {
        boolean submitted = status == RepairStatus.SUBMITTED;
        boolean reviewingSupplement = status == RepairStatus.AWAITING_SUPPLEMENT && supplement.hasSubmission();
        if (!submitted && !reviewingSupplement) {
            return "";
        }
        String reviewedStatus = "<input type='hidden' name='reviewedStatus' value='" + status.name() + "'>";
        StringBuilder body = new StringBuilder("<h2>審查報修申請</h2>")
                .append(actionForm(id, csrf, "accept", "受理",
                        reviewedStatus + "<label>原因（選填）<input name='reason' maxlength='500'></label>"));
        if (submitted) {
            body.append(actionForm(id, csrf, "request", "要求補件", reviewedStatus + """
                    <label>需補充的資料<textarea name='requiredInformation' rows='2' maxlength='2000' required></textarea></label>
                    """));
        }
        String rejectionInputs = """
                <label>拒絕原因<textarea name='reason' rows='2' maxlength='2000' required></textarea></label>
                """;
        if (submitted) {
            rejectionInputs += "<label>聯絡單位或處理方式（選填）<input name='referral' maxlength='500'></label>";
        }
        body.append(actionForm(id, csrf, "reject", submitted ? "拒絕受理（非修繕範圍）" : "拒絕受理（補件不合格）",
                reviewedStatus + rejectionInputs));
        if (submitted) {
            body.append(actionForm(id, csrf, "duplicate", "拒絕受理（重複通報）", reviewedStatus + """
                    <label>既有案件編號<input name='existingCaseId' type='number' min='1' required></label>
                    <label>拒絕原因<textarea name='reason' rows='2' maxlength='2000' required></textarea></label>
                    """));
        }
        return body.toString();
    }

    private static String residentActions(long id, String csrf, RepairStatus status, SupplementaryInformation supplement) {
        String form = "";
        if (status == RepairStatus.AWAITING_SUPPLEMENT && !supplement.hasSubmission()) {
            form = actionForm(id, csrf, "supplement", "提交補件", """
                    <label>補充資料<textarea name='information' rows='3' maxlength='4000' required></textarea></label>
                    """);
        }
        return form + "<details class='case-action'><summary>取消報修申請</summary>"
                + actionForm(id, csrf, "cancel", "確認取消報修", """
                <label>取消原因（選填）<input name='reason' maxlength='500'></label>
                """) + "</details>";
    }

    private static String actionForm(long id, String csrf, String action, String label, String inputs) {
        return """
                <form class='case-action' method='post' action='/case'>
                    <input type='hidden' name='csrf' value='%s'><input type='hidden' name='id' value='%d'>
                    <input type='hidden' name='action' value='%s'>%s<button>%s</button>
                </form>
                """.formatted(escape(csrf), id, escape(action), inputs, escape(label));
    }

    static String caseError(long id, String csrf) {
        return page("無法更新案件", "<h1>無法更新案件</h1><p>請確認欄位、案件狀態或既有案件編號。</p>"
                + "<a href='/case?id=" + id + "'>返回報修案件</a>", csrf);
    }

    static String staleReview(long id, String csrf) {
        return page("案件狀態已變更", "<h1>案件狀態已變更</h1><p>請重新開啟案件，閱讀最新資料後再審查。</p>"
                + "<a href='/case?id=" + id + "'>重新開啟報修案件</a>", csrf);
    }

    static String message(String message) {
        return page("宿舍報修系統", "<p role='alert' class='error'>" + escape(message) + "</p><a href='/'>返回</a>", null);
    }

    private static String statusText(RepairStatus status) {
        if (status == null) {
            return "";
        }
        return switch (status) {
            case SUBMITTED -> "已提交（Submitted）";
            case AWAITING_SUPPLEMENT -> "待補件（Awaiting Supplement）";
            case PROCESSING -> "處理中（Processing）";
            case REJECTED -> "拒絕受理（Rejected）";
            case CANCELLED -> "已取消（Cancelled）";
        };
    }

    private static String cell(Object value) {
        return "<td>" + escape(value) + "</td>";
    }

    private static String term(String label, Object value) {
        return "<div><dt>" + escape(label) + "</dt><dd>" + escape(value) + "</dd></div>";
    }

    private static String page(String title, String body, String csrf) {
        String logout = csrf == null ? "" : """
                <form method='post' action='/logout'>
                    <input type='hidden' name='csrf' value='%s'>
                    <button type='submit'>登出</button>
                </form>
                """.formatted(escape(csrf));
        return """
                <!doctype html><html lang='zh-Hant'><head><meta charset='utf-8'>
                <meta name='viewport' content='width=device-width,initial-scale=1'>
                <title>%s · 宿舍報修系統</title><link rel='stylesheet' href='/style.css'></head>
                <body><header><a href='/'>宿舍報修系統</a>%s</header><main>%s</main></body></html>
                """.formatted(escape(title), logout, body);
    }

    private static String escape(Object value) {
        return value == null ? "" : value.toString().replace("&", "&amp;").replace("<", "&lt;")
                .replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#39;");
    }

    static final String FORM_SCRIPT = """
            const form = document.getElementById('repair-form');
            const button = document.getElementById('send-repair');
            const alert = document.getElementById('form-error');

            const readPhoto = (file) => new Promise((resolve, reject) => {
                const reader = new FileReader();
                reader.onload = () => resolve(reader.result.split(',', 2)[1]);
                reader.onerror = reject;
                reader.readAsDataURL(file);
            });

            form.addEventListener('input', (event) => {
                event.target.removeAttribute('aria-invalid');
                event.target.setCustomValidity('');
            });
            form.addEventListener('submit', async (event) => {
                event.preventDefault();
                button.disabled = true;
                alert.hidden = true;
                try {
                    const data = new URLSearchParams(new FormData(form));
                    for (const file of document.getElementById('photos').files) {
                        data.append('photos', await readPhoto(file));
                    }
                    const response = await fetch(form.action, { method: 'POST', body: data });
                    if (response.status === 201) {
                        location.assign(response.headers.get('Location'));
                    } else if (response.redirected) {
                        location.assign(response.url);
                    } else if (response.status === 422) {
                        const missing = (await response.text()).trim().split(String.fromCharCode(10));
                        for (const name of missing) {
                            const field = form.elements.namedItem(name);
                            field.setAttribute('aria-invalid', 'true');
                            field.setCustomValidity('請填寫此欄位。');
                        }
                        form.reportValidity();
                    } else {
                        alert.textContent = response.status === 413 ? '表單超出 16 MiB，請縮小照片後再送出。' : '案件無法送出，請稍後再試。';
                        alert.hidden = false;
                    }
                } catch (error) {
                    alert.textContent = '無法讀取照片或連線失敗，請再試一次。';
                    alert.hidden = false;
                } finally {
                    button.disabled = false;
                }
            });
            button.disabled = false;
            """;

    static final String STYLES = """
            :root { color-scheme: light; color: #16263a; background: #f5f7fa; font: 100%/1.6 system-ui, sans-serif; }
            * { box-sizing: border-box; }
            body { margin: 0; }
            header { display: flex; align-items: center; justify-content: space-between; gap: .75rem; padding: 1rem max(1rem, calc((100% - 54rem) / 2)); background: #183b57; }
            header a { color: white; font-weight: 700; text-decoration: none; }
            header form { margin: 0; padding: 0; border: 0; background: transparent; }
            header button { border: 1px solid #c4d5e3; background: transparent; padding: .35rem .75rem; }
            header button:focus-visible { outline-color: white; }
            main { max-width: 54rem; margin: 0 auto; padding: 1.5rem 1rem 3rem; }
            h1, h2 { line-height: 1.3; }
            h2 { margin-top: 1.75rem; }
            a { color: #145486; }
            form, dl { max-width: 42rem; background: white; border: 1px solid #d5dfea; padding: 1.15rem; border-radius: .6rem; }
            label { display: block; font-weight: 650; margin: 0 0 1rem; }
            input, select, textarea { display: block; width: 100%; margin-top: .25rem; padding: .55rem .65rem; border: 1px solid #798a9c; border-radius: .3rem; background: white; color: inherit; font: inherit; }
            textarea { resize: vertical; }
            [aria-invalid='true'] { border-color: #b42d29; outline: 2px solid #b42d29; }
            input:user-invalid, select:user-invalid, textarea:user-invalid { border-color: #b42d29; outline: 2px solid #b42d29; }
            button, .button { display: inline-block; border: 0; border-radius: .35rem; padding: .55rem .95rem; background: #145486; color: white; font: inherit; font-weight: 650; text-decoration: none; cursor: pointer; }
            button:disabled { opacity: .6; cursor: default; }
            :focus-visible { outline: 3px solid #115da0; outline-offset: 3px; }
            dl div { display: grid; grid-template-columns: minmax(6rem, 1fr) 3fr; gap: .5rem; padding: .3rem 0; }
            dt { font-weight: 650; }
            dd { margin: 0; white-space: pre-wrap; overflow-wrap: anywhere; }
            .photo { display: block; }
            .case-action { margin: .75rem 0; }
            summary { cursor: pointer; color: #145486; }
            .table-wrap { overflow-x: auto; }
            table { width: 100%; border-collapse: collapse; background: white; }
            th, td { vertical-align: top; text-align: left; padding: .65rem .75rem; border-bottom: 1px solid #d5dfea; }
            th { background: #e9eff6; }
            .error { color: #a92727; }
            """;
}
