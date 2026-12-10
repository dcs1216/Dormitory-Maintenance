import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

final class RepairWebViews {
    private static final DateTimeFormatter DISPLAY_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final String BRAND_MARK = "<span class='brand-mark' aria-hidden='true'><span></span></span>";

    private RepairWebViews() {}

    static String login(String error) {
        String notice = error.isEmpty() ? "" : "<p role='alert' class='error-box'>" + escape(error) + "</p>";
        return document("登入", "", "login-workspace", """
                <div class='login-shell'>
                    <div class='login-intro'>
                        %s
                        <div>
                            <p class='login-title'>宿舍報修系統</p>
                            <p class='login-description'>提交宿舍設備報修，查閱案件進度。</p>
                        </div>
                    </div>
                    <section class='login-panel' aria-labelledby='login-title'>
                        <h1 id='login-title'>登入</h1>
                        <p class='section-intro'>住民與宿舍管理員皆以 Email 登入。</p>
                        %s
                        <form method='post' action='/login' class='field-stack'>
                            <label>Email<input name='email' type='email' autocomplete='username' required></label>
                            <label>密碼<input name='password' type='password' autocomplete='current-password' required></label>
                            <button class='button' type='submit'>登入</button>
                        </form>
                    </section>
                </div>
                """.formatted(BRAND_MARK, notice));
    }

    static String caseList(User user, List<RepairCase> cases, String csrf, boolean acceptedOnly) {
        boolean resident = user instanceof Resident;
        String title = acceptedOnly ? "已受理案件" : "查詢報修紀錄";
        String intro = acceptedOnly ? "查看已受理立案的報修案件。" : resident
                ? "查看本人案件與公共空間的報修進度。" : "開啟案件查看通報資料與審查進度。";
        StringBuilder body = new StringBuilder("""
                <div class='page-heading'>
                    <div>
                        <p class='kicker'>%s</p>
                        <h1>%s</h1>
                        <p class='section-intro'>%s</p>
                    </div>
                """.formatted(resident ? "住民" : "宿舍管理員", title, intro));
        if (resident) {
            body.append("<a class='button' href='/new'><span aria-hidden='true'>＋</span>新增報修</a>");
        }
        body.append("</div>");
        if (!resident) {
            body.append("""
                    <nav class='case-tabs' aria-label='管理員案件清單'>
                        <a class='case-tab' href='/'%s>全部案件</a>
                        <a class='case-tab' href='/accepted'%s>已受理</a>
                    </nav>
                    """.formatted(acceptedOnly ? "" : " aria-current='page'", acceptedOnly ? " aria-current='page'" : ""));
        }

        if (cases.isEmpty()) {
            body.append("<p class='panel empty-state'>")
                    .append(acceptedOnly ? "目前沒有已受理案件。" : "目前沒有可查看的報修案件。")
                    .append("</p>");
        } else {
            body.append("""
                    <div class='panel records'>
                        <div class='record-grid record-head' aria-hidden='true'>
                            <span>案件編號</span><span>報修項目</span><span>位置</span><span>狀態</span><span>操作</span>
                        </div>
                        <ul class='record-list' role='list' aria-label='報修案件'>
                    """);
            for (RepairCase repairCase : cases) {
                body.append(caseListRow(repairCase, acceptedOnly));
            }
            body.append("</ul></div>");
        }
        return page(title, body.toString(), csrf);
    }

    private static String caseListRow(RepairCase repairCase, boolean acceptedOnly) {
        long id = repairCase.getCaseId();
        Map<String, Object> summary = repairCase.publicSummary();
        String href = "/case?id=" + id + (acceptedOnly ? "&amp;from=accepted" : "");
        return """
                <li class='record-grid record-row'>
                    <span class='record-id' id='case-number-%d'><span class='sr-only'>案件編號</span>#%d</span>
                    <span class='record-item'><span class='sr-only'>報修項目</span>%s</span>
                    <span class='record-location'><span class='sr-only'>位置</span>%s</span>
                    <span class='record-status'><span class='sr-only'>狀態</span>%s</span>
                    <span class='record-action'>
                        <a class='button button-secondary' href='%s' aria-describedby='case-number-%d'>查看詳情</a>
                    </span>
                </li>
                """.formatted(id, id, escape(summary.get("repairItem")), escape(summary.get("location")),
                    statusBadge(repairCase.getStatus()), href, id);
    }

    static String newCase(String csrf, RepairLocations locations) {
        return page("新增報修", """
                <div class='form-workspace'>
                    %s
                    <div class='page-heading'><div><h1>新增報修</h1>
                        <p class='section-intro'>選擇報修位置並描述設備問題。</p></div></div>
                    <div class='error-box' id='form-error' role='alert' tabindex='-1' hidden>
                        <p class='notice-title'>請補齊以下資料</p>
                        <ul id='form-error-list'></ul>
                    </div>
                    <p class='error-box' id='request-error' role='alert' tabindex='-1' hidden></p>
                    <form class='panel repair-form' id='repair-form' method='post' action='/new' novalidate>
                        <input type='hidden' name='csrf' value='%s'>
                        <div class='field-grid'>
                            <div class='field'>
                                <label for='location'>位置（寢室或公共空間）</label>
                                <select id='location' name='location' required data-required-message='請選擇報修位置。'>
                                    <option value=''>請選擇位置</option>%s
                                </select>
                                <p class='field-error' id='location-error' hidden></p>
                            </div>
                            <div class='field'>
                                <label for='repair-item'>報修項目</label>
                                <input id='repair-item' name='repairItem' maxlength='200' required data-required-message='請填寫報修項目。'>
                                <p class='field-error' id='repair-item-error' hidden></p>
                            </div>
                        </div>
                        <div class='field'>
                            <label for='description'>問題描述</label>
                            <textarea id='description' name='description' rows='5' maxlength='4000' required
                                      data-required-message='請描述設備出現的問題。'></textarea>
                            <p class='field-error' id='description-error' hidden></p>
                        </div>
                        <div class='field'>
                            <label for='photos'>照片（選填）</label>
                            <div class='attachment-control'>
                                <span class='attachment-button' aria-hidden='true'>選擇照片</span>
                                <span class='attachment-selection' id='photo-selection' role='status'>尚未選擇照片</span>
                                <input type='file' accept='image/*' multiple id='photos' aria-describedby='photo-selection'>
                            </div>
                        </div>
                        <div class='form-actions'>
                            <button class='button' id='send-repair' type='submit' disabled>送出</button>
                            <noscript><p>請開啟 JavaScript 後送出報修表單。</p></noscript>
                        </div>
                    </form>
                    <script src='/form.js' defer></script>
                </div>
                """.formatted(backLink(false), escape(csrf), locationOptions(locations, false) + locationOptions(locations, true)), csrf);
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
                             boolean manager, boolean canReview, String csrf, boolean fromAccepted) {
        long id = repairCase.getCaseId();
        RepairStatus status = repairCase.getStatus();
        String heading = backLink(fromAccepted) + """
                <div class='page-heading case-heading'>
                    <div><h1>報修案件 <span class='case-number'>#%d</span></h1></div>
                    <div class='current-status'><span class='sr-only'>目前狀態</span>%s</div>
                </div>
                """.formatted(id, statusBadge(status));
        StringBuilder information = new StringBuilder("<section class='panel'><h2>案件資料</h2><dl class='facts'>")
                .append(term("位置", details.get("location")))
                .append(term("報修項目", details.get("repairItem")));
        if (!full) {
            return page("報修案件", heading + information.append("</dl></section>"), csrf);
        }

        information.append(term("位置類型", Boolean.TRUE.equals(details.get("isPublic")) ? "公共空間" : "寢室"))
                .append(term("送出時間", details.get("submissionTime")))
                .append(term("更新時間", details.get("statusUpdateTime")));
        if (manager && details.get("reporter") instanceof Map<?, ?> reporter) {
            information.append(term("通報人", reporter.get("name") + "（" + reporter.get("email") + "）"));
        }
        if (details.get("duplicateCaseId") != null) {
            information.append(term("既有案件編號", details.get("duplicateCaseId")));
        }
        if (manager && status == RepairStatus.PROCESSING) {
            information.append(term("受理通知", repairCase.statusNotificationSent() ? "已寄出給通報住民" : "等待重寄"));
        }
        information.append(wideTerm("問題描述", details.get("description")));
        if (details.get("photos") instanceof List<?> photos && !photos.isEmpty()) {
            information.append("<div class='fact-wide'><dt>照片</dt><dd class='photos'>");
            for (int index = 1; index <= photos.size(); index++) {
                information.append("<a href='/photo?id=").append(id).append("&amp;index=").append(index)
                        .append("'>下載照片 ").append(index).append("</a>");
            }
            information.append("</dd></div>");
        }
        information.append("</dl></section>");
        SupplementaryInformation supplement = repairCase.getSupplementaryInformation();
        information.append(processingNotes((String) details.get("processingNotes"), supplement));

        String actions = "";
        if (manager && canReview) {
            actions = managerActions(id, csrf, status, supplement);
        } else if (!manager && (status == RepairStatus.SUBMITTED || status == RepairStatus.AWAITING_SUPPLEMENT)) {
            actions = residentActions(id, csrf, status, supplement);
        }
        String content = actions.isEmpty() ? "<div class='case-content'>" + information + "</div>"
                : "<div class='case-layout'><div class='case-content'>" + information + "</div>" + actions + "</div>";
        return page("報修案件", heading + content + history(repairCase.getStatusChangeHistory()), csrf);
    }

    private static String processingNotes(String reason, SupplementaryInformation supplement) {
        if (CaseStore.blank(reason) && supplement == null) {
            return "";
        }
        StringBuilder notes = new StringBuilder("<section class='panel notes'><h2>處理備註</h2><dl class='facts'>");
        if (!CaseStore.blank(reason) && (supplement == null || !reason.equals(supplement.requiredInformation()))) {
            notes.append(wideTerm("狀態變更備註", reason));
        }
        if (supplement != null) {
            notes.append(wideTerm("需補充的資料", supplement.requiredInformation()))
                    .append(term("要求補件時間", supplement.requestTime()))
                    .append(term("補件期限", supplement.getDeadline()));
            if (supplement.hasSubmission()) {
                notes.append(wideTerm("已提交的補件", supplement.submittedInformation()))
                        .append(term("補件送出時間", supplement.submissionTime()));
            }
        }
        return notes.append("</dl></section>").toString();
    }

    private static String history(List<StatusChangeRecord> records) {
        StringBuilder body = new StringBuilder("""
                <section class='panel history-panel' aria-labelledby='history-title'>
                    <h2 id='history-title'>狀態紀錄</h2>
                    <ol class='history-list' role='list'>
                """);
        for (StatusChangeRecord record : records) {
            Map<String, Object> change = record.getChangeInformation();
            RepairStatus oldStatus = (RepairStatus) change.get("oldStatus");
            RepairStatus newStatus = (RepairStatus) change.get("newStatus");
            body.append("<li class='history-entry'><div class='history-transition'>");
            if (oldStatus != null) {
                body.append("<span class='sr-only'>原狀態</span>").append(statusBadge(oldStatus))
                        .append("<span class='history-arrow' aria-hidden='true'>→</span>");
            }
            body.append("<span class='sr-only'>新狀態</span>").append(statusBadge(newStatus))
                    .append("</div><dl class='history-details'>")
                    .append(term("操作者", change.get("operator")))
                    .append(term("時間", change.get("changeTime")));
            if (!CaseStore.blank(record.getChangeReason())) {
                body.append(wideTerm("原因", record.getChangeReason()));
            }
            body.append("</dl></li>");
        }
        return body.append("</ol></section>").toString();
    }

    private static String managerActions(long id, String csrf, RepairStatus status, SupplementaryInformation supplement) {
        boolean submitted = status == RepairStatus.SUBMITTED;
        boolean reviewingSupplement = status == RepairStatus.AWAITING_SUPPLEMENT && supplement.hasSubmission();
        if (!submitted && !reviewingSupplement) {
            return "";
        }
        String reviewedStatus = "<input type='hidden' name='reviewedStatus' value='" + status.name() + "'>";
        StringBuilder body = new StringBuilder("""
                <section class='panel action-panel' aria-labelledby='review-title'>
                    <h2 id='review-title'>審查報修申請</h2>
                """).append(actionForm(id, csrf, "accept", "受理",
                        reviewedStatus + "<label>原因（選填）<input name='reason' maxlength='500'></label>"));
        if (submitted) {
            body.append(disclosure("要求補件", actionForm(id, csrf, "request", "要求補件", reviewedStatus + """
                    <label>需補充的資料<textarea name='requiredInformation' rows='2' maxlength='2000' required></textarea></label>
                    """)));
        }
        String rejectionInputs = """
                <label>拒絕原因<textarea name='reason' rows='2' maxlength='2000' required></textarea></label>
                """;
        if (submitted) {
            rejectionInputs += "<label>聯絡單位或處理方式（選填）<input name='referral' maxlength='500'></label>";
        }
        String rejectLabel = submitted ? "拒絕受理（非修繕範圍）" : "拒絕受理（補件不合格）";
        body.append(disclosure(rejectLabel, actionForm(id, csrf, "reject", rejectLabel, reviewedStatus + rejectionInputs)));
        if (submitted) {
            String duplicateLabel = "拒絕受理（重複通報）";
            body.append(disclosure(duplicateLabel, actionForm(id, csrf, "duplicate", duplicateLabel, reviewedStatus + """
                    <label>既有案件編號<input name='existingCaseId' type='number' min='1' required></label>
                    <label>拒絕原因<textarea name='reason' rows='2' maxlength='2000' required></textarea></label>
                    """)));
        }
        return body.append("</section>").toString();
    }

    private static String residentActions(long id, String csrf, RepairStatus status, SupplementaryInformation supplement) {
        String form = "";
        if (status == RepairStatus.AWAITING_SUPPLEMENT && !supplement.hasSubmission()) {
            form = actionForm(id, csrf, "supplement", "提交補件", """
                    <label>補充資料<textarea name='information' rows='3' maxlength='4000' required></textarea></label>
                    """);
        }
        return "<section class='panel action-panel' aria-labelledby='action-title'><h2 id='action-title'>案件操作</h2>"
                + form + disclosure("取消報修申請", actionForm(id, csrf, "cancel", "確認取消報修", """
                    <label>取消原因（選填）<input name='reason' maxlength='500'></label>
                    """)) + "</section>";
    }

    private static String disclosure(String label, String form) {
        return "<details class='action-disclosure'><summary>" + escape(label) + "</summary>" + form + "</details>";
    }

    private static String actionForm(long id, String csrf, String action, String label, String inputs) {
        String type = switch (action) {
            case "reject", "duplicate", "cancel" -> "button-danger";
            case "request" -> "button-secondary";
            default -> "";
        };
        return """
                <form class='case-action field-stack' method='post' action='/case'>
                    <input type='hidden' name='csrf' value='%s'><input type='hidden' name='id' value='%d'>
                    <input type='hidden' name='action' value='%s'>%s
                    <button type='submit' class='button %s'>%s</button>
                </form>
                """.formatted(escape(csrf), id, escape(action), inputs, type, escape(label));
    }

    static String caseError(long id, String csrf) {
        return page("無法更新案件", """
                <section class='panel message-panel'><h1>無法更新案件</h1>
                    <p>請確認欄位、案件狀態或既有案件編號。</p>
                    <a class='button button-secondary' href='/case?id=%d'>返回報修案件</a>
                </section>
                """.formatted(id), csrf);
    }

    static String staleReview(long id, String csrf) {
        return page("案件狀態已變更", """
                <section class='panel message-panel'><h1>案件狀態已變更</h1>
                    <p>請重新開啟案件，閱讀最新資料後再審查。</p>
                    <a class='button button-secondary' href='/case?id=%d'>重新開啟報修案件</a>
                </section>
                """.formatted(id), csrf);
    }

    static String message(String message) {
        return page("宿舍報修系統", "<div class='panel message-panel'><p role='alert' class='error-box'>"
                + escape(message) + "</p><a class='button button-secondary' href='/'>返回</a></div>", null);
    }

    private static String statusBadge(RepairStatus status) {
        String text = switch (status) {
            case SUBMITTED -> "已提交（Submitted）";
            case AWAITING_SUPPLEMENT -> "待補件（Awaiting Supplement）";
            case PROCESSING -> "處理中（Processing）";
            case REJECTED -> "拒絕受理（Rejected）";
            case CANCELLED -> "已取消（Cancelled）";
        };
        return "<span class='status status-" + status.name() + "'>" + text + "</span>";
    }

    private static String term(String label, Object value) {
        return term(label, value, "");
    }

    private static String wideTerm(String label, Object value) {
        return term(label, value, " class='fact-wide'");
    }

    private static String term(String label, Object value, String attribute) {
        Object displayed = value instanceof LocalDateTime time ? DISPLAY_TIME.format(time) : value;
        return "<div" + attribute + "><dt>" + escape(label) + "</dt><dd>" + escape(displayed) + "</dd></div>";
    }

    private static String backLink(boolean fromAccepted) {
        String url = fromAccepted ? "/accepted" : "/";
        String label = fromAccepted ? "返回已受理案件" : "返回報修紀錄";
        return "<a class='back-link' href='" + url + "'><span aria-hidden='true'>←</span>" + label + "</a>";
    }

    private static String page(String title, String body, String csrf) {
        String logout = csrf == null ? "" : """
                <form method='post' action='/logout'>
                    <input type='hidden' name='csrf' value='%s'>
                    <button class='button button-secondary' type='submit'>登出</button>
                </form>
                """.formatted(escape(csrf));
        String header = """
                <header class='site-header'><div class='site-header-content'>
                    <a class='brand' href='/'>%s<span>宿舍報修系統</span></a>%s
                </div></header>
                """.formatted(BRAND_MARK, logout);
        return document(title, header, "workspace", body);
    }

    private static String document(String title, String header, String layout, String body) {
        return """
                <!doctype html><html lang='zh-Hant'><head><meta charset='utf-8'>
                <meta name='viewport' content='width=device-width,initial-scale=1'>
                <title>%s · 宿舍報修系統</title><link rel='stylesheet' href='/style.css'></head>
                <body>%s<main class='%s'>%s</main></body></html>
                """.formatted(escape(title), header, layout, body);
    }

    private static String escape(Object value) {
        return value == null ? "" : value.toString().replace("&", "&amp;").replace("<", "&lt;")
                .replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#39;");
    }

    static final String FORM_SCRIPT = """
            const form = document.getElementById('repair-form');
            const button = document.getElementById('send-repair');
            const errorSummary = document.getElementById('form-error');
            const errorList = document.getElementById('form-error-list');
            const requestError = document.getElementById('request-error');
            const photos = document.getElementById('photos');
            const photoSelection = document.getElementById('photo-selection');
            const fields = Array.from(form.querySelectorAll('[data-required-message]'));

            const readPhoto = (file) => new Promise((resolve, reject) => {
                const reader = new FileReader();
                reader.onload = () => resolve(reader.result.split(',', 2)[1]);
                reader.onerror = reject;
                reader.readAsDataURL(file);
            });

            function showFieldErrors(names, moveFocus) {
                const missing = new Set(names);
                errorList.replaceChildren();
                for (const field of fields) {
                    const error = document.getElementById(`${field.id}-error`);
                    if (missing.has(field.name)) {
                        field.setAttribute('aria-invalid', 'true');
                        field.setAttribute('aria-describedby', error.id);
                        error.textContent = field.dataset.requiredMessage;
                        error.hidden = false;
                        const li = document.createElement('li');
                        const link = document.createElement('a');
                        link.href = `#${field.id}`;
                        link.textContent = error.textContent;
                        li.append(link);
                        errorList.append(li);
                    } else {
                        field.removeAttribute('aria-invalid');
                        field.removeAttribute('aria-describedby');
                        error.hidden = true;
                    }
                }
                errorSummary.hidden = errorList.children.length === 0;
                if (moveFocus && !errorSummary.hidden) {
                    errorSummary.focus();
                }
            }

            function showRequestError(message) {
                requestError.textContent = message;
                requestError.hidden = false;
                requestError.focus();
            }

            errorList.addEventListener('click', (event) => {
                const link = event.target.closest('a');
                if (link) {
                    event.preventDefault();
                    document.getElementById(link.hash.slice(1)).focus();
                }
            });

            form.addEventListener('input', (event) => {
                const field = event.target;
                if (field.hasAttribute('aria-invalid') && field.value.trim()) {
                    const remaining = fields.filter(item => item !== field && item.hasAttribute('aria-invalid'));
                    showFieldErrors(remaining.map(item => item.name), false);
                }
            });

            photos.addEventListener('change', () => {
                const selected = photos.files.length;
                photoSelection.textContent = selected === 0 ? '尚未選擇照片'
                    : selected === 1 ? photos.files[0].name : `已選擇 ${selected} 張照片`;
            });

            form.addEventListener('submit', async (event) => {
                event.preventDefault();
                requestError.hidden = true;
                const missing = fields.filter(field => !field.value.trim()).map(field => field.name);
                showFieldErrors(missing, true);
                if (missing.length) {
                    return;
                }

                button.disabled = true;
                button.textContent = '送出中…';
                form.setAttribute('aria-busy', 'true');
                try {
                    const data = new URLSearchParams(new FormData(form));
                    for (const file of photos.files) {
                        data.append('photos', await readPhoto(file));
                    }
                    const response = await fetch(form.action, { method: 'POST', body: data });
                    if (response.status === 201) {
                        location.assign(response.headers.get('Location'));
                    } else if (response.redirected) {
                        location.assign(response.url);
                    } else if (response.status === 422) {
                        const rejected = (await response.text()).trim().split(String.fromCharCode(10));
                        showFieldErrors(rejected, true);
                    } else if (response.status === 415) {
                        showRequestError('照片無法讀取。請選擇有效的影像檔（如 JPEG 或 PNG）。');
                    } else {
                        showRequestError(response.status === 413
                            ? '表單超出 16 MiB，請縮小照片後再送出。' : '案件無法送出，請稍後再試。');
                    }
                } catch (error) {
                    showRequestError('無法讀取照片或連線失敗，請再試一次。');
                } finally {
                    form.removeAttribute('aria-busy');
                    button.disabled = false;
                    button.textContent = '送出';
                }
            });
            button.disabled = false;
            """;

    static final String STYLES = """
            :root {
                color-scheme: light;
                font: 100%/1.55 system-ui, "Microsoft JhengHei", sans-serif;
                --canvas: #f5f6f1;
                --surface: #fff;
                --ink: #182a26;
                --muted: #4d6058;
                --line: #d8e0d9;
                --control-line: #798b83;
                --brand: #165b49;
                --brand-dark: #0d4033;
                --brand-soft: #e8f3eb;
                --focus: #8a5212;
                --danger: #912b35;
                --danger-soft: #fff0ef;
                --radius: .9rem;
                color: var(--ink);
                background: var(--canvas);
            }

            *, *::before, *::after { box-sizing: border-box; }
            [hidden] { display: none !important; }
            body { margin: 0; min-width: 0; }
            h1, h2, p, form, dl, dd { margin: 0; }
            h1, h2 { line-height: 1.22; }
            h1 { font-size: clamp(1.85rem, 3.6vw, 2.65rem); font-weight: 760; letter-spacing: -.025em; }
            h2 { font-size: 1.25rem; font-weight: 740; }
            a { color: var(--brand-dark); text-underline-offset: .18em; }
            a:hover { color: var(--brand); }
            :focus-visible { outline: 3px solid var(--focus); outline-offset: 3px; }
            .sr-only {
                position: absolute;
                width: 1px;
                height: 1px;
                padding: 0;
                margin: -1px;
                overflow: hidden;
                clip-path: inset(50%);
                white-space: nowrap;
                border: 0;
            }

            /* Shared page frame and controls */
            .site-header { background: var(--surface); border-bottom: 1px solid var(--line); }
            .site-header-content, .workspace {
                width: min(100% - clamp(1.5rem, 7vw, 5rem), 70rem);
                margin-inline: auto;
            }
            .site-header-content {
                min-height: 4.25rem;
                display: flex;
                align-items: center;
                justify-content: space-between;
                gap: .75rem;
            }
            .brand {
                display: inline-flex;
                align-items: center;
                min-height: 2.75rem;
                gap: .7rem;
                color: var(--ink);
                font-size: 1rem;
                font-weight: 750;
                text-decoration: none;
            }
            .brand-mark {
                position: relative;
                display: inline-block;
                flex: none;
                width: 2rem;
                height: 2rem;
                border-radius: .65rem;
                color: white;
                background: var(--brand);
            }
            .brand-mark > span {
                position: absolute;
                inset: .49rem .54rem;
                border: .095rem solid currentColor;
                border-radius: .15rem;
            }
            .brand-mark > span::before {
                content: "";
                position: absolute;
                inset: .21rem .14rem auto;
                height: .08rem;
                background: currentColor;
                box-shadow: 0 .2rem 0 currentColor;
            }
            .workspace { padding-block: clamp(1.7rem, 4vw, 3.5rem) 3.5rem; }
            .form-workspace, .message-panel { width: min(100%, 50rem); }
            .form-workspace { margin-inline: auto; }
            .page-heading {
                display: flex;
                flex-wrap: wrap;
                align-items: flex-end;
                justify-content: space-between;
                gap: 1rem 1.5rem;
                margin-bottom: 1.55rem;
            }
            .page-heading > div { min-width: 0; }
            .kicker { color: var(--brand-dark); font-size: .83rem; font-weight: 740; margin-bottom: .55rem; }
            .section-intro { margin-top: .6rem; color: var(--muted); }
            .back-link { display: inline-flex; align-items: center; gap: .5rem; min-height: 2.75rem; margin: -.55rem 0 .6rem; }
            .back-link span { font-size: 1.2rem; }
            .panel {
                min-width: 0;
                border: 1px solid var(--line);
                border-radius: var(--radius);
                background: var(--surface);
                padding: clamp(1.1rem, 2.7vw, 1.75rem);
            }
            .panel h2 + dl { margin-top: .85rem; }
            .message-panel p { margin: .85rem 0 1rem; }
            .button {
                display: inline-flex;
                align-items: center;
                justify-content: center;
                gap: .4rem;
                min-height: 2.75rem;
                padding: .62rem 1rem;
                border: 1px solid transparent;
                border-radius: .55rem;
                color: white;
                background: var(--brand);
                font: inherit;
                font-weight: 710;
                line-height: 1.3;
                text-align: center;
                text-decoration: none;
                cursor: pointer;
            }
            .button:hover { color: white; background: var(--brand-dark); }
            .button-secondary { color: var(--brand-dark); background: var(--surface); border-color: var(--control-line); }
            .button-secondary:hover { color: var(--brand-dark); background: var(--brand-soft); }
            .button-danger { background: var(--danger); }
            .button-danger:hover { background: #71202a; }
            .button:disabled { opacity: .7; cursor: wait; }
            .button:disabled:hover { background: var(--brand); }

            /* Sign-in */
            .login-workspace {
                display: grid;
                align-items: center;
                width: min(100% - clamp(1.5rem, 7vw, 5rem), 61rem);
                min-height: 100vh;
                min-height: 100svh;
                margin-inline: auto;
                padding-block: 1.5rem;
            }
            .login-shell {
                display: grid;
                grid-template-columns: minmax(0, 1.04fr) minmax(0, 1fr);
                border-radius: 1.3rem;
                border: 1px solid var(--line);
                background: var(--surface);
                box-shadow: 0 1.5rem 5rem #152e2017;
                overflow: hidden;
            }
            .login-intro {
                position: relative;
                isolation: isolate;
                display: flex;
                flex-direction: column;
                justify-content: space-between;
                min-height: 26rem;
                gap: 3rem;
                padding: clamp(1.5rem, 5vw, 4rem);
                color: #fbfff9;
                background: linear-gradient(145deg, #215846, #14382e 66%, #102b24);
            }
            .login-intro::after {
                position: absolute;
                z-index: -1;
                inset: 0;
                content: "";
                background: repeating-radial-gradient(ellipse at 98% 16%, transparent 0 1.28rem, #e3f6df16 1.32rem 1.39rem, transparent 1.43rem 1.75rem);
                mask-image: linear-gradient(153deg, transparent 9%, #000 68%, transparent 95%);
            }
            .login-intro .brand-mark { background: #e5f2e7; color: #174334; }
            .login-title { font-size: clamp(2rem, 4.2vw, 3rem); line-height: 1.22; font-weight: 780; }
            .login-description { margin-top: 1rem; color: #e0f1e5; max-width: 19rem; }
            .login-panel { padding: clamp(1.5rem, 5vw, 4rem); align-self: center; min-width: 0; }
            .login-panel form { margin-top: 1.5rem; }
            .login-panel .error-box { margin-top: 1rem; }
            .login-panel button { width: 100%; margin-top: .4rem; }

            /* Case list and labeled status */
            .case-tabs { display: flex; flex-wrap: wrap; gap: .5rem; margin-bottom: 1rem; }
            .case-tab {
                display: inline-flex;
                align-items: center;
                min-height: 2.75rem;
                padding: .45rem .9rem;
                border: 1px solid var(--control-line);
                border-radius: .55rem;
                color: var(--brand-dark);
                background: var(--surface);
                font-weight: 690;
                text-decoration: none;
            }
            .case-tab:hover { color: var(--brand-dark); background: var(--brand-soft); }
            .case-tab[aria-current='page'] { color: white; border-color: var(--brand); background: var(--brand); }
            .records { padding: 0; }
            .record-list, .history-list { padding: 0; margin: 0; list-style: none; }
            .record-grid {
                display: grid;
                grid-template-columns: minmax(4.5rem, .7fr) minmax(0, 1.55fr) minmax(0, .95fr)
                    minmax(0, 1.4fr) minmax(6rem, .75fr);
                gap: 1rem;
                align-items: center;
                padding: .9rem 1.35rem;
            }
            .record-head {
                color: var(--muted);
                background: #edf2ec;
                border-radius: var(--radius) var(--radius) 0 0;
                font-size: .87rem;
                font-weight: 720;
            }
            .record-row { min-height: 4.35rem; border-top: 1px solid var(--line); }
            .record-row > span { min-width: 0; overflow-wrap: anywhere; }
            .record-id { font-weight: 750; }
            .record-action .button { padding: .5rem .7rem; font-size: .9rem; white-space: nowrap; }
            .record-item { font-weight: 675; }
            .record-location, .empty-state { color: var(--muted); }
            .status {
                display: inline-flex;
                align-items: center;
                gap: .42rem;
                max-width: 100%;
                border-radius: .45rem;
                padding: .27rem .52rem;
                font-size: .8rem;
                line-height: 1.35;
                font-weight: 710;
                overflow-wrap: anywhere;
                color: #2e536a;
                background: #eaf2f7;
            }
            .status::before { content: ""; flex: none; width: .38rem; height: .38rem; border-radius: 50%; background: currentColor; }
            .status-AWAITING_SUPPLEMENT { color: #6e450f; background: #fff0d8; }
            .status-PROCESSING { color: #1a563b; background: #e4f2e7; }
            .status-REJECTED { color: #8b2630; background: #fbe9e9; }
            .status-CANCELLED { color: #4b5754; background: #edf0ee; }

            /* Report form and validation */
            .field-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 1.1rem; }
            .repair-form { display: grid; gap: 1.25rem; }
            .field, .field-stack { display: grid; gap: .92rem; min-width: 0; }
            .field { gap: .45rem; align-content: start; }
            label { display: grid; gap: .4rem; color: var(--ink); font-size: .95rem; font-weight: 690; }
            input:not([type='hidden']), select, textarea {
                width: 100%;
                min-width: 0;
                min-height: 2.85rem;
                padding: .55rem .7rem;
                border: 1px solid var(--control-line);
                border-radius: .52rem;
                background: var(--surface);
                color: var(--ink);
                font: inherit;
                font-size: 1rem;
                font-weight: 450;
            }
            textarea { min-height: 5rem; resize: vertical; }
            .attachment-control {
                position: relative;
                display: flex;
                align-items: center;
                gap: .65rem;
                min-height: 2.85rem;
                padding: .28rem;
                border: 1px solid var(--control-line);
                border-radius: .52rem;
            }
            .attachment-button {
                flex: none;
                padding: .42rem .65rem;
                border-radius: .33rem;
                background: var(--brand-soft);
                color: var(--brand-dark);
                font-weight: 680;
            }
            .attachment-selection { color: var(--muted); font-size: .9rem; min-width: 0; overflow-wrap: anywhere; }
            .attachment-control input[type='file'] {
                position: absolute;
                inset: 0;
                height: 100%;
                opacity: 0;
                cursor: pointer;
            }
            .attachment-control:focus-within { outline: 3px solid var(--focus); outline-offset: 3px; }
            .form-actions { padding-top: .9rem; border-top: 1px solid var(--line); }
            .form-actions button { min-width: 7rem; }
            .field [aria-invalid='true'] { border: 2px solid var(--danger); }
            .error-box {
                background: var(--danger-soft);
                color: #78232c;
                border: 1px solid #ce8b90;
                border-radius: .6rem;
                padding: .8rem 1rem;
            }
            .error-box:focus { outline: 3px solid var(--focus); outline-offset: 3px; }
            .form-workspace > .error-box { margin-bottom: .9rem; }
            .notice-title { font-weight: 740; }
            .error-box ul { margin: .35rem 0 0; padding-inline-start: 1.3rem; }
            .error-box a, .field-error { color: var(--danger); }
            .field-error { font-size: .9rem; font-weight: 680; }

            /* Case detail, review actions and history */
            .case-number, dd { font-variant-numeric: tabular-nums; }
            .case-heading { align-items: center; }
            .current-status .status { padding: .46rem .68rem; font-size: .89rem; }
            .case-layout {
                display: grid;
                grid-template-columns: minmax(0, 1.65fr) minmax(17rem, 1fr);
                align-items: start;
                gap: 1.15rem;
            }
            .case-content { display: grid; gap: 1.15rem; min-width: 0; }
            .facts, .history-details { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 0 1.15rem; }
            .facts > div, .history-details > div { min-width: 0; }
            .facts > div { border-top: 1px solid var(--line); padding-block: .75rem; }
            .facts > div:last-child { padding-bottom: .15rem; }
            .fact-wide { grid-column: 1 / -1; }
            dt { color: var(--muted); font-weight: 680; font-size: .86rem; }
            dd { margin-top: .18rem; overflow-wrap: anywhere; white-space: pre-wrap; }
            .notes { border-inline-start: 3px solid #54816f; }
            .photos { display: flex; flex-wrap: wrap; gap: .45rem; }
            .photos a { padding: .35rem .6rem; border-radius: .4rem; background: var(--brand-soft); }
            .action-panel { border-top: .25rem solid var(--brand); }
            .action-panel > h2 { margin-bottom: .95rem; }
            .case-action { gap: .85rem; }
            .case-action .button { justify-self: start; }
            .action-disclosure { margin-top: .55rem; border-top: 1px solid var(--line); }
            .action-disclosure > summary {
                min-height: 2.75rem;
                padding-block: .65rem;
                border-radius: .3rem;
                color: var(--ink);
                font-weight: 670;
                cursor: pointer;
            }
            .action-disclosure > summary::marker { color: var(--brand); }
            .action-disclosure > summary:hover { color: var(--brand-dark); background: var(--brand-soft); }
            .action-disclosure > form { margin-block: .25rem .75rem; }
            .history-panel { margin-top: 1.15rem; }
            .history-list { margin-top: .85rem; border-inline-start: 1px solid var(--line); }
            .history-entry { position: relative; padding: .65rem 0 .8rem 1rem; }
            .history-entry::before {
                position: absolute;
                top: 1.25rem;
                inset-inline-start: -.27rem;
                width: .5rem;
                height: .5rem;
                border-radius: 50%;
                background: var(--brand);
                content: "";
            }
            .history-transition { display: flex; flex-wrap: wrap; align-items: center; gap: .4rem; margin-bottom: .4rem; }
            .history-details { color: var(--muted); font-size: .9rem; max-width: 38rem; }
            .history-details .fact-wide { margin-top: .4rem; }

            @media (max-width: 52rem) {
                .case-layout { grid-template-columns: 1fr; }
                .record-grid { gap: .65rem; padding-inline: 1rem; }
            }

            @media (max-width: 40rem) {
                .login-shell { grid-template-columns: 1fr; }
                .login-intro { min-height: 0; gap: 1.25rem; }
                .login-description { margin-top: .5rem; }
                .login-workspace { align-items: start; }
                .field-grid, .facts, .history-details { grid-template-columns: 1fr; }
                .history-details { gap: .4rem; }
                .page-heading { margin-bottom: 1.15rem; }
                .case-heading { gap: .55rem; }
                .record-head { display: none; }
                .records { border: 0; background: transparent; }
                .record-list { display: grid; gap: .7rem; }
                .record-row {
                    grid-template-columns: minmax(0, .7fr) minmax(0, 1.3fr);
                    grid-template-areas: "number status" "item item" "location location" "action action";
                    gap: .22rem .6rem;
                    min-height: 0;
                    border: 1px solid var(--line);
                    border-radius: .75rem;
                    background: var(--surface);
                }
                .record-id { grid-area: number; }
                .record-item { grid-area: item; }
                .record-location { grid-area: location; }
                .record-status { grid-area: status; justify-self: end; }
                .record-action { grid-area: action; justify-self: end; margin-top: .35rem; }
            }
            """;
}
