(() => {
    let authHeader = sessionStorage.getItem('teqtron_auth') || '';
    let currentUser = sessionStorage.getItem('teqtron_user') || '';
    let queueItems = [];
    let selectedSequenceId = null;
    let activeTouchChannel = 'EMAIL_TOUCH_1';
    let reviewStartedAt = Date.now();
    let editMode = false;

    const $ = (id) => document.getElementById(id);

    function showToast(msg, isError = false) {
        const t = $('toast');
        t.textContent = msg;
        t.className = 'toast' + (isError ? ' error' : '');
        setTimeout(() => t.classList.add('hidden'), 4500);
    }

    async function api(path, options = {}) {
        const headers = Object.assign({}, options.headers || {});
        if (authHeader) headers['Authorization'] = authHeader;
        if (options.body && !(options.body instanceof FormData) && !headers['Content-Type']) {
            headers['Content-Type'] = 'application/json';
        }
        const res = await fetch(path, Object.assign({}, options, { headers }));
        if (res.status === 401) {
            openLogin();
            throw new Error('Authentication required');
        }
        const text = await res.text();
        let data = null;
        try { data = text ? JSON.parse(text) : null; } catch { data = text; }
        if (!res.ok) {
            throw new Error((data && data.error) ? data.error : `Request failed (${res.status})`);
        }
        return data;
    }

    function openLogin() {
        $('loginModal').classList.remove('hidden');
    }

    function closeLogin() {
        $('loginModal').classList.add('hidden');
        $('userBadge').textContent = `Signed in: ${currentUser}`;
        $('btnLogout').classList.remove('hidden');
    }

    $('loginForm').addEventListener('submit', async (e) => {
        e.preventDefault();
        const user = $('loginUsername').value.trim();
        const pass = $('loginPassword').value;
        authHeader = 'Basic ' + btoa(user + ':' + pass);
        try {
            const me = await api('/api/v1/auth/me');
            currentUser = me.username;
            sessionStorage.setItem('teqtron_auth', authHeader);
            sessionStorage.setItem('teqtron_user', currentUser);
            $('loginError').classList.add('hidden');
            closeLogin();
            await refreshAll();
        } catch (err) {
            authHeader = '';
            $('loginError').textContent = 'Invalid username or password.';
            $('loginError').classList.remove('hidden');
        }
    });

    $('btnLogout').addEventListener('click', () => {
        sessionStorage.removeItem('teqtron_auth');
        sessionStorage.removeItem('teqtron_user');
        authHeader = '';
        currentUser = '';
        openLogin();
    });

    // Navigation
    document.querySelectorAll('.nav-item:not(.disabled)').forEach(btn => {
        btn.addEventListener('click', () => {
            document.querySelectorAll('.nav-item').forEach(b => b.classList.remove('active'));
            btn.classList.add('active');
            const screen = btn.dataset.screen;
            document.querySelectorAll('.screen').forEach(s => s.classList.remove('active'));
            $('screen-' + screen).classList.add('active');
            if (screen === 'queue') loadQueue();
            if (screen === 'accounts') loadAccounts();
            if (screen === 'posts') loadPosts();
            if (screen === 'knowledge') loadKnowledgeTab();
            if (screen === 'results') loadResults();
        });
    });

    document.querySelectorAll('.subtab').forEach(btn => {
        btn.addEventListener('click', () => {
            document.querySelectorAll('.subtab').forEach(b => b.classList.remove('active'));
            btn.classList.add('active');
            document.querySelectorAll('.subtab-panel').forEach(p => p.classList.remove('active'));
            $('subtab-' + btn.dataset.subtab).classList.add('active');
        });
    });

    // Header Actions
    $('btnSeedDemo').addEventListener('click', async () => {
        try {
            const r = await api('/api/v1/pilot/seed-demo', { method: 'POST' });
            showToast(`Loaded illustrative pilot data (${r.draftsCreated} drafts created).`);
            await refreshAll();
        } catch (err) { showToast(err.message, true); }
    });

    $('btnRunDaily').addEventListener('click', async () => {
        try {
            showToast('Running daily Orchestrator pipeline (Prospector -> Researcher -> Writer)...');
            const run = await api('/api/v1/pilot/runs/daily', { method: 'POST' });
            showToast(run.summary || 'Daily run complete.');
            await refreshAll();
        } catch (err) { showToast(err.message, true); }
    });

    async function refreshAll() {
        await Promise.all([loadHeaderAndKpis(), loadQueue(), loadAccounts(), loadPosts()]);
    }

    async function loadHeaderAndKpis() {
        try {
            const [metrics, runs] = await Promise.all([
                api('/api/v1/pilot/metrics'),
                api('/api/v1/pilot/runs')
            ]);
            $('kpiWaiting').textContent = metrics.draftsWaiting;
            $('kpiApprovedWeek').textContent = metrics.approvedThisWeek;
            $('kpiLightEditPct').textContent = `${metrics.lightEditApprovalRatePct}%`;
            $('kpiRepliesMeetings').textContent = metrics.totalReplies;
            $('kpiMeetingsCount').textContent = metrics.totalMeetingsBooked;

            $('badgeQueue').textContent = metrics.draftsWaiting;
            $('badgePosts').textContent = metrics.postDraftsWaiting;

            if (metrics.dryRunMode) {
                $('dryRunBadge').classList.remove('hidden');
            } else {
                $('dryRunBadge').classList.add('hidden');
            }
            $('toggleDryRun').checked = metrics.dryRunMode;

            const latest = runs && runs.length ? runs[0] : null;
            if (latest) {
                $('dailyRunStatus').textContent =
                    `Daily run 06:00 · ${latest.accountsScanned} accounts scanned · ${latest.draftsCreated} drafts`;
            }
        } catch (err) {
            console.warn(err);
        }
    }

    // =========================================================================
    // SCREEN 1: APPROVAL QUEUE
    // =========================================================================
    $('queueStatusFilter').addEventListener('change', loadQueue);

    async function loadQueue() {
        const status = $('queueStatusFilter').value;
        try {
            queueItems = await api(`/api/v1/queue?status=${status}`);
            const list = $('queueList');
            if (!queueItems.length) {
                list.innerHTML = `<div class="empty-state">No drafts in <strong>${status}</strong>.<br/>Click "Load Demo Data" or "Run Daily 06:00 Job" to populate the queue.</div>`;
                $('queueDetail').innerHTML = '<div class="empty-state">Queue is empty.</div>';
                return;
            }
            if (!selectedSequenceId || !queueItems.some(i => i.sequenceGroupId === selectedSequenceId)) {
                selectedSequenceId = queueItems[0].sequenceGroupId;
                reviewStartedAt = Date.now();
                editMode = false;
            }
            list.innerHTML = queueItems.map(item => `
                <div class="queue-item ${item.sequenceGroupId === selectedSequenceId ? 'selected' : ''}" data-seq="${item.sequenceGroupId}">
                    <div class="queue-item-top">
                        <span class="queue-company">${escapeHtml(item.account ? item.account.companyName : 'Account')}</span>
                        <span class="score-badge">${item.icpScore}</span>
                    </div>
                    <div class="queue-meta">${escapeHtml(item.offerLineDisplay)} · ${escapeHtml(truncate(item.brief ? item.brief.whyNow : '', 52))}</div>
                </div>
            `).join('');

            list.querySelectorAll('.queue-item').forEach(el => {
                el.addEventListener('click', () => {
                    selectedSequenceId = el.dataset.seq;
                    reviewStartedAt = Date.now();
                    editMode = false;
                    activeTouchChannel = 'EMAIL_TOUCH_1';
                    renderQueueDetail();
                    loadQueueSelectionHighlight();
                });
            });
            renderQueueDetail();
        } catch (err) { showToast(err.message, true); }
    }

    function loadQueueSelectionHighlight() {
        document.querySelectorAll('.queue-item').forEach(el => {
            el.classList.toggle('selected', el.dataset.seq === selectedSequenceId);
        });
    }

    function renderQueueDetail() {
        const item = queueItems.find(i => i.sequenceGroupId === selectedSequenceId);
        if (!item) return;

        const emailDrafts = item.drafts.filter(d => d.channel.startsWith('EMAIL_TOUCH_'));
        const activeEmail = emailDrafts.find(d => d.channel === activeTouchChannel) || emailDrafts[0];
        const linkedinDraft = item.drafts.find(d => d.channel === 'LINKEDIN_NOTE');
        const contact = item.contact;
        const brief = item.brief;
        const acc = item.account;

        const flagsHtml = activeEmail && activeEmail.claimsFlagged
            ? `<div class="flag-box"><strong>Claim check flagged for reviewer:</strong><br/>${escapeHtml(activeEmail.claimsFlagged).replace(/\n/g, '<br/>')}</div>`
            : '';

        const sourceHtml = brief && brief.triggerSourceLink
            ? ` · <a href="${escapeHtml(brief.triggerSourceLink)}" target="_blank" rel="noopener">Verify trigger source ↗</a>`
            : ' · <span class="status-chip warn">No source URL</span>';

        $('queueDetail').innerHTML = `
            <div class="detail-header">
                <div>
                    <div class="detail-title">
                        ${escapeHtml(acc ? acc.companyName : '')}
                        ${contact ? `· ${escapeHtml((contact.firstName || '') + ' ' + (contact.lastName || ''))}, ${escapeHtml(contact.roleTitle || '')}` : ''}
                    </div>
                    <div class="detail-sub">
                        ${escapeHtml(item.offerLineDisplay)} · Score ${item.icpScore} (Fit ${acc?.fitScore}/Intent ${acc?.intentScore}/Timing ${acc?.timingScore})
                        · ${escapeHtml(contact ? contact.email : '')} · Country: ${escapeHtml(contact ? contact.country : acc?.country || '')}
                    </div>
                </div>
                <span class="status-chip ${activeEmail?.status === 'APPROVED' || activeEmail?.status === 'SENT' ? 'ok' : ''}">
                    ${activeEmail ? activeEmail.status : ''} · v${activeEmail ? activeEmail.version : 1}
                </span>
            </div>

            <div class="why-now-box">
                <strong>Why now:</strong> ${escapeHtml(brief ? brief.whyNow : '')}${sourceHtml}
                ${brief && brief.likelyPain ? `<div style="margin-top:6px;font-size:12px;color:#334155;"><strong>Likely pain:</strong> ${escapeHtml(brief.likelyPain)}</div>` : ''}
            </div>

            ${flagsHtml}

            <div class="touch-tabs">
                ${emailDrafts.map((d, idx) => `
                    <button class="touch-tab ${activeEmail && d.id === activeEmail.id ? 'active' : ''}" data-channel="${d.channel}">
                        Email ${idx + 1} of ${emailDrafts.length} (${d.status === 'SCHEDULED_FOLLOWUP' ? 'Scheduled' : d.status})
                    </button>
                `).join('')}
            </div>

            ${activeEmail ? `
                <div class="draft-section">
                    <div class="draft-label-row">
                        <span>${activeEmail.channel.replace('_', ' ')} · Subject: ${escapeHtml(activeEmail.subject || '')}</span>
                        <span>${activeEmail.scheduledForDate ? 'Scheduled: ' + activeEmail.scheduledForDate : ''}</span>
                    </div>
                    ${editMode ? `
                        <input id="editEmailSubject" class="input" style="margin-bottom:8px;" value="${escapeHtml(activeEmail.subject || '')}" />
                        <textarea id="editEmailBody" class="input" rows="7">${escapeHtml(activeEmail.body || '')}</textarea>
                    ` : `<div class="draft-body">${escapeHtml(activeEmail.body || '')}</div>`}
                </div>
            ` : ''}

            ${linkedinDraft ? `
                <div class="draft-section">
                    <div class="draft-label-row">
                        <span>LinkedIn Note (Sent by hand) · <span id="liCharCount">${(linkedinDraft.body || '').length}</span> / 300 characters</span>
                        <span>Status: ${linkedinDraft.status}</span>
                    </div>
                    ${editMode ? `
                        <textarea id="editLinkedinBody" class="input" rows="3" maxlength="299">${escapeHtml(linkedinDraft.body || '')}</textarea>
                    ` : `<div class="draft-body">${escapeHtml(linkedinDraft.body || '')}</div>`}
                </div>
            ` : ''}

            <div class="action-bar">
                ${activeEmail && activeEmail.status === 'PENDING_REVIEW' ? `
                    <button id="btnApproveEmail" class="btn-primary">Approve email</button>
                ` : ''}
                ${activeEmail && activeEmail.status === 'APPROVED' ? `
                    <button id="btnSendApproved" class="btn-primary">Send approved email via Gmail</button>
                ` : ''}
                ${linkedinDraft ? `
                    <button id="btnCopyLinkedin" class="btn-secondary">Copy LinkedIn note</button>
                ` : ''}
                <button id="btnToggleEdit" class="btn-secondary">${editMode ? 'Save edits' : 'Edit'}</button>
                ${activeEmail && activeEmail.status !== 'SENT' && activeEmail.status !== 'REJECTED' ? `
                    <button id="btnRejectDraft" class="btn-secondary">Reject with reason</button>
                ` : ''}
            </div>
        `;

        $('queueDetail').querySelectorAll('.touch-tab').forEach(tab => {
            tab.addEventListener('click', () => {
                activeTouchChannel = tab.dataset.channel;
                editMode = false;
                renderQueueDetail();
            });
        });

        if ($('editLinkedinBody')) {
            $('editLinkedinBody').addEventListener('input', (e) => {
                $('liCharCount').textContent = e.target.value.length;
            });
        }

        if ($('btnToggleEdit')) {
            $('btnToggleEdit').addEventListener('click', async () => {
                if (!editMode) {
                    editMode = true;
                    renderQueueDetail();
                    return;
                }
                try {
                    if (activeEmail) {
                        await api(`/api/v1/drafts/${activeEmail.id}/edit`, {
                            method: 'PATCH',
                            body: JSON.stringify({
                                subject: $('editEmailSubject').value,
                                body: $('editEmailBody').value
                            })
                        });
                    }
                    if (linkedinDraft && $('editLinkedinBody')) {
                        await api(`/api/v1/drafts/${linkedinDraft.id}/edit`, {
                            method: 'PATCH',
                            body: JSON.stringify({
                                subject: linkedinDraft.subject,
                                body: $('editLinkedinBody').value
                            })
                        });
                    }
                    editMode = false;
                    showToast('Draft edits saved (new version logged).');
                    await loadQueue();
                } catch (err) { showToast(err.message, true); }
            });
        }

        if ($('btnApproveEmail')) {
            $('btnApproveEmail').addEventListener('click', async () => {
                const elapsed = Math.max(1, Math.round((Date.now() - reviewStartedAt) / 1000));
                try {
                    const payload = {
                        subject: editMode && $('editEmailSubject') ? $('editEmailSubject').value : activeEmail.subject,
                        body: editMode && $('editEmailBody') ? $('editEmailBody').value : activeEmail.body,
                        reviewDurationSeconds: elapsed,
                        sendImmediately: !$('toggleDryRun').checked
                    };
                    const res = await api(`/api/v1/drafts/${activeEmail.id}/approve`, {
                        method: 'PATCH',
                        body: JSON.stringify(payload)
                    });
                    editMode = false;
                    showToast(res.status === 'SENT'
                        ? `Approved & sent email to ${contact?.email} via Gmail!`
                        : `Approved by ${currentUser} (Dry-run mode is ON — email held from sending).`);
                    await refreshAll();
                } catch (err) { showToast(err.message, true); }
            });
        }

        if ($('btnSendApproved')) {
            $('btnSendApproved').addEventListener('click', async () => {
                try {
                    await api(`/api/v1/outreach/send/${activeEmail.id}`, { method: 'POST' });
                    showToast(`Email sent to ${contact?.email} and logged in HubSpot.`);
                    await refreshAll();
                } catch (err) { showToast(err.message, true); }
            });
        }

        if ($('btnCopyLinkedin')) {
            $('btnCopyLinkedin').addEventListener('click', async () => {
                const textToCopy = editMode && $('editLinkedinBody') ? $('editLinkedinBody').value : linkedinDraft.body;
                try {
                    await navigator.clipboard.writeText(textToCopy);
                    const elapsed = Math.max(1, Math.round((Date.now() - reviewStartedAt) / 1000));
                    await api(`/api/v1/drafts/${linkedinDraft.id}/linkedin-manual?reviewDurationSeconds=${elapsed}`, { method: 'POST' });
                    showToast('LinkedIn note copied to clipboard! Paste and send manually from your LinkedIn profile.');
                    await refreshAll();
                } catch (err) { showToast(err.message, true); }
            });
        }

        if ($('btnRejectDraft')) {
            $('btnRejectDraft').addEventListener('click', () => {
                $('rejectDraftId').value = activeEmail.id;
                $('rejectNote').value = '';
                $('rejectModal').classList.remove('hidden');
            });
        }
    }

    // Reject Modal
    $('btnCancelReject').addEventListener('click', () => $('rejectModal').classList.add('hidden'));
    $('rejectForm').addEventListener('submit', async (e) => {
        e.preventDefault();
        const draftId = $('rejectDraftId').value;
        const elapsed = Math.max(1, Math.round((Date.now() - reviewStartedAt) / 1000));
        try {
            await api(`/api/v1/drafts/${draftId}/reject`, {
                method: 'PATCH',
                body: JSON.stringify({
                    reason: $('rejectReason').value,
                    note: $('rejectNote').value.trim(),
                    reviewDurationSeconds: elapsed
                })
            });
            $('rejectModal').classList.add('hidden');
            showToast('Draft rejected. Lesson saved to Claude Memory and HubSpot.');
            await refreshAll();
        } catch (err) { showToast(err.message, true); }
    });

    // =========================================================================
    // SCREEN 2: ACCOUNTS
    // =========================================================================
    $('accountOfferFilter').addEventListener('change', loadAccounts);
    $('csvFileInput').addEventListener('change', async (e) => {
        const file = e.target.files[0];
        if (!file) return;
        const formData = new FormData();
        formData.append('file', file);
        try {
            const imported = await api('/api/v1/prospects/import', { method: 'POST', body: formData });
            showToast(`Imported ${imported.length} compliant US/Canada contacts.`);
            await refreshAll();
        } catch (err) { showToast(err.message, true); }
        e.target.value = '';
    });

    async function loadAccounts() {
        const offer = $('accountOfferFilter').value;
        const url = offer ? `/api/v1/accounts?offerLine=${offer}` : '/api/v1/accounts';
        try {
            const accounts = await api(url);
            $('badgeAccounts').textContent = accounts.length;
            const tbody = $('accountsTableBody');
            if (!accounts.length) {
                tbody.innerHTML = '<tr><td colspan="7" class="empty-state">No accounts yet.</td></tr>';
                return;
            }
            tbody.innerHTML = accounts.map(a => `
                <tr>
                    <td><strong>${escapeHtml(a.companyName)}</strong><br/><span class="muted">${escapeHtml(a.domain || '')}</span></td>
                    <td>${escapeHtml(a.offerLine)}</td>
                    <td><strong>${a.icpScore}</strong> <span class="muted">(${a.fitScore}/${a.intentScore}/${a.timingScore})</span></td>
                    <td>${escapeHtml(a.country || '-')}</td>
                    <td><span class="status-chip ${a.status === 'DRAFTED' || a.status === 'REPLIED' || a.status === 'MEETING_BOOKED' ? 'ok' : (a.status.startsWith('DROPPED') ? 'bad' : '')}">${a.status}</span></td>
                    <td>${escapeHtml(a.hubspotCompanyId || 'Local only')}</td>
                    <td>
                        ${a.icpScore >= 70 && !a.status.startsWith('DROPPED')
                            ? `<button class="btn-secondary btn-sm btn-gen-account" data-id="${a.id}">Research &amp; Draft</button>`
                            : '<span class="muted">—</span>'}
                    </td>
                </tr>
            `).join('');

            tbody.querySelectorAll('.btn-gen-account').forEach(btn => {
                btn.addEventListener('click', async () => {
                    try {
                        showToast('Running Researcher + Writer sub-agents...');
                        const drafts = await api(`/api/v1/drafts/generate/${btn.dataset.id}`, { method: 'POST' });
                        showToast(`Generated ${drafts.length} drafts for approval.`);
                        await refreshAll();
                    } catch (err) { showToast(err.message, true); }
                });
            });
        } catch (err) { showToast(err.message, true); }
    }

    // =========================================================================
    // SCREEN 3: POST DRAFTS
    // =========================================================================
    $('btnGeneratePosts').addEventListener('click', async () => {
        try {
            const r = await api('/api/v1/pilot/runs/weekly-posts', { method: 'POST' });
            showToast(`Drafted ${r.created} weekly LinkedIn posts.`);
            await refreshAll();
        } catch (err) { showToast(err.message, true); }
    });

    async function loadPosts() {
        try {
            const posts = await api('/api/v1/posts');
            const container = $('postsList');
            if (!posts.length) {
                container.innerHTML = '<div class="empty-state">No weekly LinkedIn post drafts yet.</div>';
                return;
            }
            container.innerHTML = posts.map(p => `
                <div class="card" style="margin-bottom:0;">
                    <div class="card-header-row">
                        <strong>${escapeHtml(p.targetPersonaOrAuthor || 'Teqtron Company Page')}</strong>
                        <span class="status-chip ${p.status === 'PUBLISHED' ? 'ok' : ''}">${p.status}</span>
                    </div>
                    <div class="muted">${escapeHtml(p.offerLine)} · ${escapeHtml(p.subject || '')}</div>
                    <div class="draft-body" style="margin:10px 0;">${escapeHtml(p.body)}</div>
                    <div class="action-bar">
                        <button class="btn-primary btn-sm btn-publish-post" data-id="${p.id}" data-body="${escapeHtml(p.body)}">Copy &amp; Mark Published</button>
                        <button class="btn-secondary btn-sm btn-reject-post" data-id="${p.id}">Reject</button>
                    </div>
                </div>
            `).join('');

            container.querySelectorAll('.btn-publish-post').forEach(btn => {
                btn.addEventListener('click', async () => {
                    try {
                        await navigator.clipboard.writeText(btn.dataset.body);
                        await api(`/api/v1/drafts/${btn.dataset.id}/linkedin-manual`, { method: 'POST' });
                        showToast('Post copied to clipboard and marked Published!');
                        await refreshAll();
                    } catch (err) { showToast(err.message, true); }
                });
            });
            container.querySelectorAll('.btn-reject-post').forEach(btn => {
                btn.addEventListener('click', () => {
                    $('rejectDraftId').value = btn.dataset.id;
                    $('rejectNote').value = '';
                    $('rejectModal').classList.remove('hidden');
                });
            });
        } catch (err) { showToast(err.message, true); }
    }

    // =========================================================================
    // SCREEN 4: KNOWLEDGE & ICPS
    // =========================================================================
    async function loadKnowledgeTab() {
        await Promise.all([loadIcps(), loadKbItems(), loadDncList(), loadInboxes()]);
    }

    async function loadIcps() {
        const icps = await api('/api/v1/icps');
        $('subtab-icps').innerHTML = icps.map(icp => `
            <div class="card">
                <div class="card-header-row">
                    <h3>${escapeHtml(icp.displayName)}</h3>
                    <span class="status-chip ${icp.signedOffByLead ? 'ok' : 'warn'}">
                        ${icp.signedOffByLead ? 'Signed off by practice lead' : 'Awaiting lead sign-off'}
                    </span>
                </div>
                <div class="form-grid">
                    <div><label class="muted">Who buys</label><textarea class="input icp-buyers" data-id="${icp.id}" rows="2">${escapeHtml(icp.buyerPersonas || '')}</textarea></div>
                    <div><label class="muted">Signals the agent watches for</label><textarea class="input icp-signals" data-id="${icp.id}" rows="2">${escapeHtml(icp.targetSignals || '')}</textarea></div>
                    <div><label class="muted">Approved proof we can cite</label><textarea class="input icp-proof" data-id="${icp.id}" rows="2">${escapeHtml(icp.approvedProofSummary || '')}</textarea></div>
                    <div><label class="muted">Search keywords (comma-separated)</label><textarea class="input icp-kw" data-id="${icp.id}" rows="2">${escapeHtml(icp.searchKeywords || '')}</textarea></div>
                </div>
                <div class="action-bar" style="align-items:center;">
                    <label class="toggle-wrap"><input type="checkbox" class="icp-enabled" data-id="${icp.id}" ${icp.pilotEnabled ? 'checked' : ''} /> Enabled in pilot</label>
                    <label class="toggle-wrap"><input type="checkbox" class="icp-signed" data-id="${icp.id}" ${icp.signedOffByLead ? 'checked' : ''} /> Lead sign-off</label>
                    <button class="btn-primary btn-sm btn-save-icp" data-id="${icp.id}">Save ICP</button>
                </div>
            </div>
        `).join('');

        $('subtab-icps').querySelectorAll('.btn-save-icp').forEach(btn => {
            btn.addEventListener('click', async () => {
                const id = Number(btn.dataset.id);
                const existing = icps.find(i => i.id === id);
                existing.buyerPersonas = document.querySelector(`.icp-buyers[data-id="${id}"]`).value;
                existing.targetSignals = document.querySelector(`.icp-signals[data-id="${id}"]`).value;
                existing.approvedProofSummary = document.querySelector(`.icp-proof[data-id="${id}"]`).value;
                existing.searchKeywords = document.querySelector(`.icp-kw[data-id="${id}"]`).value;
                existing.pilotEnabled = document.querySelector(`.icp-enabled[data-id="${id}"]`).checked;
                existing.signedOffByLead = document.querySelector(`.icp-signed[data-id="${id}"]`).checked;
                try {
                    await api(`/api/v1/icps/${id}`, { method: 'PUT', body: JSON.stringify(existing) });
                    showToast(`Updated ICP for ${existing.displayName}.`);
                    await loadIcps();
                } catch (err) { showToast(err.message, true); }
            });
        });
    }

    $('kbForm').addEventListener('submit', async (e) => {
        e.preventDefault();
        try {
            await api('/api/v1/knowledge', {
                method: 'POST',
                body: JSON.stringify({
                    offerLine: $('kbOfferLine').value || null,
                    type: $('kbType').value,
                    title: $('kbTitle').value.trim(),
                    sourceRef: $('kbSource').value.trim(),
                    content: $('kbContent').value.trim()
                })
            });
            $('kbForm').reset();
            showToast('Saved to Teqtron Knowledge Base.');
            await loadKbItems();
        } catch (err) { showToast(err.message, true); }
    });

    async function loadKbItems() {
        const items = await api('/api/v1/knowledge');
        $('kbList').innerHTML = items.map(k => `
            <div class="card" style="margin-bottom:0;">
                <div class="card-header-row">
                    <div><strong>${escapeHtml(k.title)}</strong> <span class="status-chip">${k.type}</span> <span class="muted">${k.offerLine || 'GLOBAL'}</span></div>
                    <button class="btn-secondary btn-sm btn-del-kb" data-id="${k.id}">Remove</button>
                </div>
                <div>${escapeHtml(k.content)}</div>
                <div class="muted" style="margin-top:6px;">Source: ${escapeHtml(k.sourceRef || '-')} · Approved by: ${escapeHtml(k.approvedByLead || '-')}</div>
            </div>
        `).join('');
        $('kbList').querySelectorAll('.btn-del-kb').forEach(b => b.addEventListener('click', async () => {
            await api(`/api/v1/knowledge/${b.dataset.id}`, { method: 'DELETE' });
            showToast('Removed from Knowledge Base.');
            await loadKbItems();
        }));
    }

    $('dncForm').addEventListener('submit', async (e) => {
        e.preventDefault();
        try {
            await api('/api/v1/dnc', {
                method: 'POST',
                body: JSON.stringify({
                    companyName: $('dncCompany').value.trim() || null,
                    domain: $('dncDomain').value.trim() || null,
                    email: $('dncEmail').value.trim() || null,
                    category: $('dncCategory').value,
                    reason: $('dncReason').value.trim()
                })
            });
            $('dncForm').reset();
            showToast('Added to Do-Not-Contact list.');
            await loadDncList();
        } catch (err) { showToast(err.message, true); }
    });

    async function loadDncList() {
        const list = await api('/api/v1/dnc');
        $('dncList').innerHTML = list.length ? list.map(d => `
            <div class="card" style="margin-bottom:0;">
                <div class="card-header-row">
                    <div><strong>${escapeHtml(d.companyName || d.domain || d.email)}</strong> <span class="status-chip bad">${d.category}</span></div>
                    <button class="btn-secondary btn-sm btn-del-dnc" data-id="${d.id}">Remove</button>
                </div>
                <div class="muted">Domain: ${escapeHtml(d.domain || '-')} · Email: ${escapeHtml(d.email || '-')} · Reason: ${escapeHtml(d.reason || '-')}</div>
            </div>
        `).join('') : '<div class="empty-state">No Do-Not-Contact entries yet.</div>';
        $('dncList').querySelectorAll('.btn-del-dnc').forEach(b => b.addEventListener('click', async () => {
            await api(`/api/v1/dnc/${b.dataset.id}`, { method: 'DELETE' });
            showToast('Removed DNC entry.');
            await loadDncList();
        }));
    }

    async function loadInboxes() {
        const inboxes = await api('/api/v1/inboxes');
        $('inboxesList').innerHTML = inboxes.map(i => `
            <div class="card" style="margin-bottom:0;">
                <div class="card-header-row">
                    <div><strong>${escapeHtml(i.emailAddress)}</strong> (${escapeHtml(i.displayName || '')})</div>
                    <div>
                        <span class="status-chip ${i.spfVerified ? 'ok' : 'warn'}">SPF</span>
                        <span class="status-chip ${i.dkimVerified ? 'ok' : 'warn'}">DKIM</span>
                        <span class="status-chip ${i.dmarcVerified ? 'ok' : 'warn'}">DMARC</span>
                        <span class="status-chip ${i.warmed ? 'ok' : 'warn'}">${i.warmed ? 'Warmed' : 'Not warmed'}</span>
                    </div>
                </div>
                <div class="muted">Sending domain: ${escapeHtml(i.sendingDomain || '-')} · Daily cap per inbox: ${i.dailyCap}</div>
            </div>
        `).join('');
    }

    // =========================================================================
    // SCREEN 5: PILOT RESULTS
    // =========================================================================
    $('toggleDryRun').addEventListener('change', async (e) => {
        try {
            await api(`/api/v1/pilot/dry-run?enabled=${e.target.checked}`, { method: 'PUT' });
            showToast(e.target.checked ? 'Dry-run mode ENABLED (email sending blocked).' : 'Dry-run mode DISABLED (live sending active within caps).');
            await loadHeaderAndKpis();
        } catch (err) { showToast(err.message, true); }
    });

    $('btnGenerateWeeklyLearning').addEventListener('click', async () => {
        try {
            await api('/api/v1/pilot/learning/generate', { method: 'POST' });
            showToast('Weekly learning summary & proposals generated.');
            await loadResults();
        } catch (err) { showToast(err.message, true); }
    });

    async function loadResults() {
        try {
            const [m, proposals, runs] = await Promise.all([
                api('/api/v1/pilot/metrics'),
                api('/api/v1/pilot/learning/proposals'),
                api('/api/v1/pilot/runs')
            ]);

            $('resultsTargetGrid').innerHTML = `
                <div class="kpi-card"><div class="kpi-value">${m.lightEditApprovalRatePct}%</div><div class="kpi-label">Light-edit approvals (Target ≥ 70%)</div></div>
                <div class="kpi-card"><div class="kpi-value">${Math.round(m.avgReviewerTimeSeconds)}s</div><div class="kpi-label">Avg reviewer time (Target &lt; 180s)</div></div>
                <div class="kpi-card"><div class="kpi-value">${m.messagesSentWithoutApproval}</div><div class="kpi-label">Sent without approval (Target: 0)</div></div>
                <div class="kpi-card"><div class="kpi-value">${m.bounceRatePct}%</div><div class="kpi-label">Bounce rate (Target &lt; 3%)</div></div>
                <div class="kpi-card"><div class="kpi-value">${m.totalReplies} / ${m.totalMeetingsBooked}</div><div class="kpi-label">Replies / Meetings booked</div></div>
                <div class="kpi-card"><div class="kpi-value">$${m.totalSpendUsd.toFixed(2)}</div><div class="kpi-label">Total API spend ${m.costPerMeetingUsd != null ? `($${m.costPerMeetingUsd}/mtg)` : ''}</div></div>
            `;

            $('offerStatsBody').innerHTML = Object.values(m.statsByOfferLine || {}).map(s => `
                <tr><td>${escapeHtml(s.displayName)}</td><td>${s.accounts}</td><td>${s.draftsSent}</td><td>${s.replies}</td><td>${s.meetingsBooked}</td></tr>
            `).join('');

            const rejEntries = Object.entries(m.rejectionReasonsBreakdown || {});
            $('rejectionBreakdown').innerHTML = rejEntries.length
                ? rejEntries.map(([k, v]) => `<div style="margin-bottom:4px;"><span class="status-chip bad">${k}</span> <strong>${v}</strong></div>`).join('')
                : '<div class="muted">No rejections recorded yet.</div>';

            $('costBreakdown').innerHTML = `
                <strong>Cost Breakdown:</strong> Claude $${m.totalClaudeUsd.toFixed(2)} · Apollo $${m.totalApolloUsd.toFixed(2)} · HubSpot $${m.totalHubspotUsd.toFixed(2)} · Opt-outs: ${m.totalOptOuts}
            `;

            $('weeklyProposalsList').innerHTML = proposals.length ? proposals.map(p => `
                <div class="card" style="margin-bottom:0;">
                    <div class="card-header-row">
                        <strong>${escapeHtml(p.weekLabel)}</strong>
                        <span class="status-chip ${p.status === 'ACCEPTED' ? 'ok' : ''}">${p.status}</span>
                    </div>
                    <p>${escapeHtml(p.summary)}</p>
                    <div class="muted"><strong>Scoring suggestion:</strong> ${escapeHtml(p.proposedScoringChanges)}</div>
                    <div class="muted"><strong>Prompt suggestion:</strong> ${escapeHtml(p.proposedPromptChanges)}</div>
                    ${p.status === 'PENDING' ? `
                        <div class="action-bar">
                            <button class="btn-primary btn-sm btn-accept-prop" data-id="${p.id}">Accept into Memory</button>
                            <button class="btn-secondary btn-sm btn-dismiss-prop" data-id="${p.id}">Dismiss</button>
                        </div>
                    ` : ''}
                </div>
            `).join('') : '<div class="empty-state">No weekly learning proposals yet.</div>';

            $('weeklyProposalsList').querySelectorAll('.btn-accept-prop').forEach(b => b.addEventListener('click', async () => {
                await api(`/api/v1/pilot/learning/proposals/${b.dataset.id}/review?accept=true`, { method: 'POST' });
                showToast('Accepted weekly proposal into Agent Memory.');
                await loadResults();
            }));
            $('weeklyProposalsList').querySelectorAll('.btn-dismiss-prop').forEach(b => b.addEventListener('click', async () => {
                await api(`/api/v1/pilot/learning/proposals/${b.dataset.id}/review?accept=false`, { method: 'POST' });
                showToast('Dismissed weekly proposal.');
                await loadResults();
            }));

            $('runsList').innerHTML = runs.length ? runs.map(r => `
                <div class="card" style="margin-bottom:0;">
                    <strong>${escapeHtml(r.runType)}</strong> · <span class="status-chip ${r.status === 'COMPLETED' ? 'ok' : 'bad'}">${r.status}</span>
                    <div class="muted">${escapeHtml(r.summary || '')} (Scanned: ${r.accountsScanned}, Qualified: ${r.accountsQualified}, DNC dropped: ${r.accountsDroppedDnc}, Geo dropped: ${r.accountsDroppedGeo}, Drafts: ${r.draftsCreated})</div>
                </div>
            `).join('') : '<div class="empty-state">No pipeline runs recorded yet.</div>';
        } catch (err) { showToast(err.message, true); }
    }

    function escapeHtml(s) {
        return String(s ?? '')
            .replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;')
            .replace(/"/g, '&quot;').replace(/'/g, '&#39;');
    }
    function truncate(s, max) {
        if (!s) return '';
        return s.length > max ? s.slice(0, max - 1) + '…' : s;
    }

    // Boot
    if (authHeader && currentUser) {
        closeLogin();
        refreshAll();
    } else {
        openLogin();
    }
})();
