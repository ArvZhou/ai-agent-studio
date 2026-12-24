/* Agent Studio frontend: SSE chat, skills, MCP tools, uploads. */
(() => {
    'use strict';

    const $ = (selector, root = document) => root.querySelector(selector);

    const state = {
        threadId: loadThreadId(),
        userId: loadUserId(),
        pending: [],
        files: [],
        skills: [],
        streaming: false,
        uploading: false,
        abort: null,
        emptyTemplate: null,
        explicitSkill: null,
        slash: { open: false, items: [], index: 0 },
        finxOverview: null,
        lastTraceId: null,
        mode: 'finxscope',
        modeBusy: false,
    };

    const icons = {
        send: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8"><path d="M4 12l16-8-4.5 16-4-6.5L4 12z" stroke-linejoin="round"/></svg>',
        stop: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8"><rect x="7" y="7" width="10" height="10" rx="2" fill="currentColor" stroke="none"/></svg>',
    };

    document.addEventListener('DOMContentLoaded', init);

    function init() {
        state.emptyTemplate = $('#empty-state').cloneNode(true);
        updateSessionLabel();
        bindEvents();
        loadMode();
        loadStatus();
        loadFinXScope();
        loadSkills();
        loadMcpTools();
        loadFiles();
    }

    function bindEvents() {
        $('#composer').addEventListener('submit', event => {
            event.preventDefault();
            if (state.streaming) {
                return;
            }
            send();
        });

        $('#input').addEventListener('keydown', event => {
            if (state.slash.open) {
                if (event.key === 'ArrowDown' || event.key === 'ArrowUp') {
                    event.preventDefault();
                    const count = state.slash.items.length;
                    if (count) {
                        const delta = event.key === 'ArrowDown' ? 1 : -1;
                        state.slash.index = (state.slash.index + delta + count) % count;
                        renderSlashItems();
                    }
                    return;
                }
                if (event.key === 'Enter' || event.key === 'Tab') {
                    event.preventDefault();
                    chooseSlash(state.slash.index);
                    return;
                }
                if (event.key === 'Escape') {
                    event.preventDefault();
                    closeSlashMenu();
                    return;
                }
            }
            if (event.key === 'Enter' && !event.shiftKey && !event.isComposing) {
                event.preventDefault();
                if (!state.streaming) {
                    send();
                }
            }
        });

        $('#input').addEventListener('input', () => {
            autoGrow();
            updateSlashMenu();
        });

        $('#send-btn').addEventListener('click', event => {
            if (state.streaming) {
                event.preventDefault();
                state.abort?.abort();
            }
        });

        $('#attach-btn').addEventListener('click', () => $('#file-input').click());
        $('#file-input').addEventListener('click', event => event.stopPropagation());
        $('#file-input').addEventListener('change', event => {
            uploadFiles(event.target.files);
            event.target.value = '';
        });

        const zone = $('#upload-zone');
        zone.addEventListener('click', () => $('#file-input').click());
        zone.addEventListener('dragover', event => {
            event.preventDefault();
            zone.classList.add('dragover');
        });
        zone.addEventListener('dragleave', () => zone.classList.remove('dragover'));
        zone.addEventListener('drop', event => {
            event.preventDefault();
            zone.classList.remove('dragover');
            uploadFiles(event.dataTransfer.files);
        });

        document.addEventListener('dragover', event => event.preventDefault());
        document.addEventListener('drop', event => event.preventDefault());

        $('#messages').addEventListener('click', event => {
            const suggestion = event.target.closest('.suggestion');
            if (suggestion && !state.streaming) {
                send(suggestion.dataset.prompt || '');
            }
        });

        $('#reload-skills').addEventListener('click', reloadSkills);
        $('#new-chat').addEventListener('click', resetChat);
        $('#mode-toggle').addEventListener('click', toggleMode);
        $('#sidebar-toggle').addEventListener('click', () => $('.app').classList.toggle('sidebar-open'));
        $('#finxscope-detail').addEventListener('click', openFinXScopeDetail);
        $('#finxscope-summary').addEventListener('click', openFinXScopeDetail);

        $('#modal').addEventListener('click', event => {
            if (event.target.dataset.close) {
                closeModal();
            }
        });
        document.addEventListener('click', event => {
            if (state.slash.open
                && !event.target.closest('#slash-menu')
                && event.target !== $('#input')) {
                closeSlashMenu();
            }
        });
        document.addEventListener('keydown', event => {
            if (event.key === 'Escape') {
                closeModal();
                $('.app').classList.remove('sidebar-open');
            }
        });
    }

    /* ---------------- chat ---------------- */

    async function send(promptText) {
        const input = $('#input');
        const text = (typeof promptText === 'string' ? promptText : input.value).trim();
        const attachments = [...state.pending];
        const forcedSkill = state.explicitSkill;
        if (!text && attachments.length === 0) {
            return;
        }
        if (state.streaming) {
            return;
        }

        removeEmptyState();
        appendUserMessage(text, attachments, forcedSkill);

        input.value = '';
        autoGrow();
        state.pending = [];
        state.explicitSkill = null;
        renderAttachmentChips();
        renderSkillChip();
        closeSlashMenu();

        const ctx = createAssistantMessage();
        state.streaming = true;
        state.abort = new AbortController();
        setComposerState();

        try {
            const response = await fetch('/api/chat/stream', {
                method: 'POST',
                headers: {
                    'Content-Type': 'application/json',
                    'X-User-Id': state.userId,
                    'X-Session-Id': state.threadId,
                },
                body: JSON.stringify({
                    message: text,
                    threadId: state.threadId,
                    attachmentIds: attachments.map(a => a.id),
                    skill: forcedSkill || null,
                }),
                signal: state.abort.signal,
            });

            if (!response.ok) {
                let message = response.statusText;
                try {
                    const payload = await response.json();
                    message = payload.message || payload.error || message;
                } catch (ignored) { /* not json */ }
                throw new Error(message);
            }

            await readSse(response.body, event => handleEvent(event, ctx));
            finishMessage(ctx);
        } catch (error) {
            if (error.name === 'AbortError') {
                appendError(ctx, '已停止生成');
            } else {
                appendError(ctx, error.message || '请求失败');
            }
        } finally {
            state.streaming = false;
            state.abort = null;
            setComposerState();
        }
    }

    async function readSse(stream, onEvent) {
        if (!stream) {
            return;
        }
        const reader = stream.getReader();
        const decoder = new TextDecoder();
        let buffer = '';

        while (true) {
            const { done, value } = await reader.read();
            if (done) {
                break;
            }
            buffer += decoder.decode(value, { stream: true });
            buffer = buffer.replace(/\r\n/g, '\n');
            let index;
            while ((index = buffer.indexOf('\n\n')) >= 0) {
                const chunk = buffer.slice(0, index);
                buffer = buffer.slice(index + 2);
                dispatchSseChunk(chunk, onEvent);
            }
        }
        if (buffer.trim()) {
            dispatchSseChunk(buffer, onEvent);
        }
    }

    function dispatchSseChunk(chunk, onEvent) {
        const data = chunk.split('\n')
            .filter(line => line.startsWith('data:'))
            .map(line => line.slice(5).replace(/^ /, ''))
            .join('\n');
        if (!data) {
            return;
        }
        try {
            onEvent(JSON.parse(data));
        } catch (error) {
            console.warn('Unparsable SSE chunk', chunk);
        }
    }

    function handleEvent(event, ctx) {
        switch (event.type) {
            case 'start':
                if (event.threadId && event.threadId !== state.threadId) {
                    state.threadId = event.threadId;
                    saveThreadId(state.threadId);
                    updateSessionLabel();
                }
                applyStartMeta(ctx, event);
                break;
            case 'delta':
                appendDelta(ctx, event.text || '');
                break;
            case 'reasoning':
                appendReasoning(ctx, event.text || '');
                break;
            case 'tool_call':
                addToolCall(ctx, event);
                break;
            case 'tool_result':
                addToolResult(ctx, event);
                break;
            case 'done':
                finishMessage(ctx);
                break;
            case 'error':
                appendError(ctx, event.message || 'Agent 执行失败');
                break;
            default:
                break;
        }
    }

    function applyStartMeta(ctx, event) {
        const parts = [];
        if (event.intent) {
            const name = event.intent.name || event.intent.id || 'intent';
            const confidence = typeof event.intent.confidence === 'number'
                ? ` ${Math.round(event.intent.confidence * 100)}%`
                : '';
            parts.push(`意图 ${name}${confidence}`);
        }
        if (event.skill) {
            parts.push(`技能 ${event.skill}`);
        }
        if (event.traceId) {
            state.lastTraceId = event.traceId;
            parts.push(`trace ${String(event.traceId).slice(-8)}`);
        }
        if (event.securityWarning && event.securityWarning.length) {
            parts.push('安全提示');
        }
        if (event.warnings && event.warnings.length) {
            parts.push('权限过滤');
        }
        if (!parts.length) {
            return;
        }
        const meta = document.createElement('div');
        meta.className = 'finx-meta';
        meta.textContent = parts.join(' · ');
        ctx.bubble.insertBefore(meta, ctx.content);
    }

    function createAssistantMessage() {
        const message = document.createElement('div');
        message.className = 'msg assistant';
        message.innerHTML = `
            <div class="avatar">AI</div>
            <div class="bubble">
                <div class="content"><span class="typing"><span></span><span></span><span></span></span></div>
                <div class="tool-events"></div>
            </div>`;
        $('#messages').append(message);
        scrollToBottom();
        return {
            message,
            bubble: $('.bubble', message),
            content: $('.content', message),
            tools: $('.tool-events', message),
            text: '',
            toolsByName: new Map(),
            reasoning: null,
            renderPending: false,
            finished: false,
        };
    }

    function appendDelta(ctx, text) {
        if (!text) {
            return;
        }
        if (!ctx.text) {
            ctx.content.innerHTML = '';
            ctx.bubble.classList.add('streaming');
        }
        ctx.text += text;
        scheduleRender(ctx);
    }

    function scheduleRender(ctx) {
        if (ctx.renderPending) {
            return;
        }
        ctx.renderPending = true;
        const render = () => {
            ctx.renderPending = false;
            ctx.content.innerHTML = renderMarkdown(ctx.text);
            scrollToBottom();
        };
        if (window.requestAnimationFrame) {
            window.requestAnimationFrame(render);
        } else {
            setTimeout(render, 16);
        }
    }

    function appendReasoning(ctx, text) {
        if (!ctx.reasoning) {
            const details = document.createElement('details');
            details.className = 'reasoning';
            details.innerHTML = '<summary>思考过程</summary><div></div>';
            ctx.bubble.insertBefore(details, ctx.content);
            ctx.reasoning = $('div', details);
        }
        ctx.reasoning.textContent += text;
    }

    function addToolCall(ctx, event) {
        const chip = document.createElement('div');
        chip.className = 'tool-chip';
        const args = formatToolArgs(event.arguments);
        chip.innerHTML = `
            <div class="tool-chip-head">
                <span class="status-dot"></span>
                <span class="tool-name">${escapeHtml(event.name || 'tool')}</span>
                <span class="tool-args">${escapeHtml(args)}</span>
            </div>`;
        ctx.tools.append(chip);
        if (!ctx.toolsByName.has(event.name)) {
            ctx.toolsByName.set(event.name, []);
        }
        ctx.toolsByName.get(event.name).push(chip);
        scrollToBottom();
    }

    function addToolResult(ctx, event) {
        const chips = ctx.toolsByName.get(event.name) || [];
        const chip = [...chips].reverse().find(item => !item.classList.contains('done'));
        if (!chip) {
            return;
        }
        chip.classList.add('done');
        const preview = event.preview || '';
        if (preview && !/^exitCode:\s*0/.test(preview)) {
            chip.classList.add('failed');
        }
        const details = document.createElement('details');
        details.innerHTML = `<summary>查看输出</summary><pre>${escapeHtml(preview)}</pre>`;
        chip.append(details);
        scrollToBottom();
    }

    function appendError(ctx, message) {
        ctx.bubble.classList.remove('streaming');
        if (!ctx.content.textContent.trim()) {
            ctx.content.innerHTML = '';
        }
        const error = document.createElement('div');
        error.className = 'error-text';
        error.textContent = '错误：' + message;
        ctx.bubble.append(error);
        ctx.finished = true;
        scrollToBottom();
    }

    function finishMessage(ctx) {
        if (ctx.finished) {
            return;
        }
        ctx.finished = true;
        ctx.bubble.classList.remove('streaming');
        if (ctx.text) {
            ctx.content.innerHTML = renderMarkdown(ctx.text);
        }
        const typing = $('.typing', ctx.content);
        if (typing) {
            typing.remove();
        }
        if (!ctx.text && !ctx.tools.children.length) {
            const note = document.createElement('div');
            note.className = 'file-meta';
            note.textContent = 'Agent 没有返回内容。';
            ctx.content.append(note);
        }
        scrollToBottom();
    }

    function appendUserMessage(text, attachments, skill) {
        const message = document.createElement('div');
        message.className = 'msg user';
        const attachmentLine = attachments.length
            ? `<div class="file-meta" style="margin-top:7px">附件：${attachments.map(a => escapeHtml(a.name)).join('、')}</div>`
            : '';
        const skillLine = skill
            ? `<div class="file-meta" style="margin-top:7px">技能：${escapeHtml(skill)}</div>`
            : '';
        message.innerHTML = `
            <div class="avatar">你</div>
            <div class="bubble">
                <div>${renderMarkdown(text || '（仅附件）')}</div>
                ${attachmentLine}
                ${skillLine}
            </div>`;
        $('#messages').append(message);
        scrollToBottom();
    }

    function removeEmptyState() {
        const empty = $('#empty-state');
        if (empty) {
            empty.remove();
        }
    }

    function restoreEmptyState() {
        const messages = $('#messages');
        messages.innerHTML = '';
        if (state.emptyTemplate) {
            messages.append(state.emptyTemplate.cloneNode(true));
        }
    }

    function resetChat() {
        if (state.streaming) {
            state.abort?.abort();
        }
        state.threadId = newThreadId();
        saveThreadId(state.threadId);
        state.pending = [];
        state.explicitSkill = null;
        renderAttachmentChips();
        renderSkillChip();
        closeSlashMenu();
        restoreEmptyState();
        updateSessionLabel();
        $('#input').focus();
        toast('已开始新会话');
    }

    /* ---------------- slash skill picker ---------------- */

    function updateSlashMenu() {
        const input = $('#input');
        const match = /^\/([A-Za-z0-9_-]*)$/.exec(input.value);
        if (!match) {
            closeSlashMenu();
            return;
        }
        const query = match[1].toLowerCase();
        const items = state.skills.filter(skill =>
            !query || skill.name.toLowerCase().includes(query));
        state.slash.items = items;
        state.slash.index = Math.min(state.slash.index, Math.max(0, items.length - 1));
        state.slash.open = true;
        $('#slash-menu').hidden = false;
        renderSlashItems();
    }

    function renderSlashItems() {
        const menu = $('#slash-menu');
        const items = state.slash.items;
        if (!items.length) {
            menu.innerHTML = '<div class="slash-empty">没有匹配的技能，输入 / 查看全部</div>';
            return;
        }
        menu.innerHTML = '<div class="slash-title">选择技能 · ↑↓ 选择 · Enter 确认</div>'
            + items.map((skill, index) => `
                <div class="slash-item ${index === state.slash.index ? 'active' : ''}" data-index="${index}">
                    <div class="slash-item-name">${escapeHtml(skill.name)}</div>
                    <div class="slash-item-desc">${escapeHtml(skill.description || '')}</div>
                </div>`).join('');
        menu.querySelectorAll('.slash-item').forEach(item => {
            item.addEventListener('mouseenter', () => {
                state.slash.index = Number(item.dataset.index);
                renderSlashItems();
            });
            item.addEventListener('mousedown', event => {
                event.preventDefault();
                chooseSlash(Number(item.dataset.index));
            });
        });
    }

    function chooseSlash(index) {
        const skill = state.slash.items[index];
        if (!skill) {
            return;
        }
        state.explicitSkill = skill.name;
        const input = $('#input');
        input.value = '';
        autoGrow();
        closeSlashMenu();
        renderSkillChip();
        input.focus();
    }

    function closeSlashMenu() {
        state.slash.open = false;
        state.slash.items = [];
        state.slash.index = 0;
        const menu = $('#slash-menu');
        if (menu) {
            menu.hidden = true;
        }
    }

    function renderSkillChip() {
        const bar = $('#skill-chip-bar');
        if (!bar) {
            return;
        }
        bar.innerHTML = '';
        if (!state.explicitSkill) {
            return;
        }
        const chip = document.createElement('div');
        chip.className = 'skill-chip';
        chip.innerHTML = `<span>技能</span><strong>${escapeHtml(state.explicitSkill)}</strong>`;
        const remove = document.createElement('button');
        remove.type = 'button';
        remove.textContent = '×';
        remove.title = '取消技能';
        remove.addEventListener('click', () => {
            state.explicitSkill = null;
            renderSkillChip();
        });
        chip.append(remove);
        bar.append(chip);
    }

    function setComposerState() {
        const button = $('#send-btn');
        $('#input').disabled = state.streaming;
        $('#attach-btn').disabled = state.streaming;
        button.disabled = false;
        button.innerHTML = state.streaming ? icons.stop : icons.send;
        button.title = state.streaming ? '停止' : '发送';
        if (!state.streaming) {
            $('#input').focus();
        }
    }

    function autoGrow() {
        const input = $('#input');
        input.style.height = 'auto';
        input.style.height = Math.min(input.scrollHeight, 170) + 'px';
    }

    function scrollToBottom() {
        const messages = $('#messages');
        messages.scrollTop = messages.scrollHeight;
    }

    /* ---------------- skills ---------------- */

    async function loadSkills() {
        const list = $('#skill-list');
        try {
            state.skills = await api('/api/skills');
            list.innerHTML = '';
            if (!state.skills.length) {
                list.innerHTML = '<div class="empty-hint">未发现 skill。在 ./skills 下创建 &lt;目录&gt;/SKILL.md，然后点右上角刷新。</div>';
                return;
            }
            for (const skill of state.skills) {
                const item = document.createElement('div');
                item.className = 'skill-item';
                item.innerHTML = `
                    <div class="skill-name">${escapeHtml(skill.name)}
                        ${skill.scripts.length ? `<span class="script-badge">${skill.scripts.length} scripts</span>` : ''}
                    </div>
                    <div class="skill-desc">${escapeHtml(skill.description || '（无描述）')}</div>`;
                item.addEventListener('click', () => openSkill(skill.name));
                list.append(item);
            }
        } catch (error) {
            list.innerHTML = `<div class="empty-hint">加载失败：${escapeHtml(error.message)}</div>`;
        }
    }

    async function openSkill(name) {
        try {
            const detail = await api('/api/skills/' + encodeURIComponent(name));
            const scripts = (detail.scripts || []).map(script => `
                <div class="script-row">
                    <span>${escapeHtml(script.path)}</span>
                    <span class="type">${escapeHtml(script.type)}</span>
                </div>`).join('');
            const scriptOptions = (detail.scripts || []).map(script =>
                `<option value="${escapeHtml(script.path)}">${escapeHtml(script.path)} (${escapeHtml(script.type)})</option>`
            ).join('');
            const runner = scriptOptions ? `
                <h3>试运行脚本</h3>
                <div class="file-meta" style="margin-bottom:8px">
                    这里的运行不经过模型，直接调用后端脚本执行器，用来验证参数和输出。
                    在聊天中，Agent 会自己调用 run_skill_script 并显示工具卡片。
                </div>
                <div class="skill-run">
                    <select id="skill-run-script">${scriptOptions}</select>
                    <input id="skill-run-args" placeholder='参数 JSON 数组，例如 ["(2+3)*4"]'>
                    <button type="button" id="skill-run-btn">运行</button>
                </div>
                <pre id="skill-run-output" class="skill-run-output">点击“运行”直接执行脚本</pre>` : '';
            const body = `
                <div class="file-meta" style="margin-bottom:10px">${escapeHtml(detail.description || '')}</div>
                ${scripts ? `<h3>Scripts</h3>${scripts}` : ''}
                ${runner}
                <h3>SKILL.md</h3>
                <div>${renderMarkdown(detail.instructions || '')}</div>`;
            openModal(name, body);
            bindSkillRunner(name);
        } catch (error) {
            toast('无法读取 skill：' + error.message, true);
        }
    }

    function bindSkillRunner(name) {
        const button = $('#skill-run-btn');
        const output = $('#skill-run-output');
        if (!button || !output) {
            return;
        }
        button.addEventListener('click', async () => {
            const script = $('#skill-run-script').value;
            const raw = $('#skill-run-args').value.trim();
            let args = [];
            if (raw) {
                try {
                    const parsed = JSON.parse(raw);
                    args = Array.isArray(parsed) ? parsed.map(String) : [String(parsed)];
                } catch (error) {
                    args = raw.split(/\s+/).filter(Boolean);
                }
            }
            button.disabled = true;
            output.textContent = '运行中…';
            try {
                const result = await api('/api/skills/' + encodeURIComponent(name) + '/run', {
                    method: 'POST',
                    headers: { 'Content-Type': 'application/json' },
                    body: JSON.stringify({ script, args }),
                });
                output.textContent = `exitCode: ${result.exitCode}\n`
                    + `timedOut: ${result.timedOut}\n`
                    + `--- output ---\n${result.output || '(no output)'}`;
            } catch (error) {
                output.textContent = '运行失败：' + error.message;
            } finally {
                button.disabled = false;
            }
        });
    }

    async function reloadSkills() {
        const button = $('#reload-skills');
        button.classList.add('spinning');
        try {
            const result = await api('/api/skills/reload', { method: 'POST' });
            await loadSkills();
            toast(`已重新加载 ${result.count} 个 skill`);
        } catch (error) {
            toast('重新加载失败：' + error.message, true);
        } finally {
            button.classList.remove('spinning');
        }
    }

    /* ---------------- mcp ---------------- */

    async function loadMcpTools() {
        const list = $('#mcp-list');
        try {
            const data = await api('/api/mcp/tools');
            $('#mcp-count').textContent = String((data.tools || []).length);
            list.innerHTML = '';
            if (!data.tools || !data.tools.length) {
                list.innerHTML = `<div class="empty-hint">${escapeHtml(data.hint || '暂无 MCP 工具')}</div>`;
                return;
            }
            for (const tool of data.tools) {
                const item = document.createElement('div');
                item.className = 'mcp-item';
                item.innerHTML = `
                    <div class="mcp-name">${escapeHtml(tool.name)}</div>
                    <div class="mcp-desc">${escapeHtml(tool.description || '')}</div>`;
                list.append(item);
            }
        } catch (error) {
            list.innerHTML = `<div class="empty-hint">加载失败：${escapeHtml(error.message)}</div>`;
        }
    }

    /* ---------------- files ---------------- */

    async function loadFiles() {
        try {
            state.files = await api('/api/files');
            renderFiles();
        } catch (error) {
            $('#file-list').innerHTML = `<div class="empty-hint">加载失败：${escapeHtml(error.message)}</div>`;
        }
    }

    function renderFiles() {
        const list = $('#file-list');
        $('#file-count').textContent = String(state.files.length);
        list.innerHTML = '';
        for (const file of state.files) {
            const item = document.createElement('div');
            item.className = 'file-item';
            const thumb = file.kind === 'IMAGE'
                ? `<img class="file-thumb" src="${file.url}" alt="">`
                : `<div class="file-thumb">${escapeHtml(kindLabel(file.kind))}</div>`;
            item.innerHTML = `
                ${thumb}
                <div class="file-info">
                    <div class="file-name" title="${escapeHtml(file.name)}">${escapeHtml(file.name)}</div>
                    <div class="file-meta">${formatSize(file.size)}${file.parsed ? '' : ' · 未解析'}</div>
                </div>
                <button class="file-add" title="添加到对话">+</button>`;
            item.addEventListener('click', () => previewFile(file));
            $('.file-add', item).addEventListener('click', event => {
                event.stopPropagation();
                addPending(file);
            });
            list.append(item);
        }
        if (!state.files.length) {
            list.innerHTML = '<div class="empty-hint">还没有上传文件。</div>';
        }
    }

    async function uploadFiles(fileList) {
        const files = Array.from(fileList || []);
        if (!files.length || state.uploading) {
            return;
        }
        state.uploading = true;
        const form = new FormData();
        files.forEach(file => form.append('files', file));
        try {
            const views = await api('/api/files', { method: 'POST', body: form });
            views.forEach(view => addPending(view));
            await loadFiles();
            toast(`已上传 ${views.length} 个文件`);
        } catch (error) {
            toast('上传失败：' + error.message, true);
        } finally {
            state.uploading = false;
        }
    }

    function addPending(file) {
        if (state.pending.some(item => item.id === file.id)) {
            toast('该文件已在附件列表中');
            return;
        }
        state.pending.push(file);
        renderAttachmentChips();
    }

    function renderAttachmentChips() {
        const container = $('#attachment-chips');
        container.innerHTML = '';
        for (const file of state.pending) {
            const chip = document.createElement('div');
            chip.className = 'att-chip';
            chip.innerHTML = `<span>${escapeHtml(file.name)}</span>`;
            const remove = document.createElement('button');
            remove.type = 'button';
            remove.textContent = '×';
            remove.title = '移除';
            remove.addEventListener('click', () => {
                state.pending = state.pending.filter(item => item.id !== file.id);
                renderAttachmentChips();
            });
            chip.append(remove);
            container.append(chip);
        }
    }

    async function previewFile(file) {
        try {
            const data = await api('/api/files/' + encodeURIComponent(file.id));
            let body;
            if (file.kind === 'IMAGE') {
                body = `<img src="${file.url}" alt="${escapeHtml(file.name)}">
                        <div class="file-meta" style="margin-top:10px">${escapeHtml(data.text || '')}</div>`;
            } else {
                const text = data.text || '';
                body = `<div class="file-meta" style="margin-bottom:10px">${escapeHtml(file.summary || '')}</div>
                        <pre>${escapeHtml(text || '（没有提取到文本内容）')}</pre>`;
            }
            openModal(file.name, body);
        } catch (error) {
            toast('无法读取文件：' + error.message, true);
        }
    }

    /* ---------------- FinXScope foundation ---------------- */

    async function loadFinXScope() {
        const summary = $('#finxscope-summary');
        try {
            const overview = await api('/api/finxscope/overview');
            state.finxOverview = overview;
            summary.innerHTML = '';
            for (const layer of overview.layers || []) {
                const row = document.createElement('div');
                row.className = 'finx-layer';
                row.innerHTML = `
                    <span class="finx-dot ${layer.enabled ? 'on' : 'off'}"></span>
                    <span class="finx-layer-name">${escapeHtml(layer.name)}</span>
                    <span class="finx-layer-status">${layer.enabled ? 'READY' : 'OFF'}</span>`;
                summary.append(row);
            }
            const counters = (overview.metrics || {}).counters || {};
            $('#finxscope-foot').textContent = overview.runtimeMode === 'normal'
                ? '普通模式 · FinXScope 未启用'
                : `请求 ${counters.finxscope_requests_total || 0}`
                    + ` · 拦截 ${counters.finxscope_rejected_total || 0}`
                    + ` · ${overview.enabled ? 'v' + overview.version : '已关闭'}`;
        } catch (error) {
            summary.innerHTML = `<div class="empty-hint">底座加载失败：${escapeHtml(error.message)}</div>`;
        }
    }

    async function openFinXScopeDetail() {
        try {
            const [overview, audit, metrics] = await Promise.all([
                api('/api/finxscope/overview'),
                api('/api/finxscope/audit?limit=8'),
                api('/api/finxscope/metrics'),
            ]);
            const layers = (overview.layers || []).map(layer => `
                <div class="finx-detail-layer">
                    <div><strong>${escapeHtml(layer.name)}</strong>
                        <span class="finx-tag">${escapeHtml(layer.status)}</span></div>
                    <pre>${escapeHtml(JSON.stringify(layer.stats || {}, null, 2))}</pre>
                </div>`).join('');
            const audits = (audit || []).map(item => `
                <div class="script-row">
                    <span>${escapeHtml(item.traceId || '')} · ${escapeHtml(item.intentName || item.intentId || '-')} · ${escapeHtml(item.status || '')}</span>
                    <span class="type">${escapeHtml(item.effectiveSkill || '-')}</span>
                </div>`).join('') || '<div class="empty-hint">暂无审计记录</div>';
            const modeText = overview.runtimeMode === 'normal'
                ? '普通模式（FinXScope 未启用）'
                : 'FinXScope 模式';
            const body = `
                <div class="file-meta" style="margin-bottom:10px">
                    ${escapeHtml(overview.name)} ${escapeHtml(overview.version)}
                    · ${modeText}
                    · trace ${escapeHtml(overview.traceId || '-')}
                </div>
                <h3>底座分层</h3>
                <div class="finx-detail-grid">${layers}</div>
                <h3>最近审计</h3>
                ${audits}
                <h3>指标</h3>
                <pre>${escapeHtml(JSON.stringify(metrics, null, 2))}</pre>`;
            openModal('FinXScope 底座', body);
        } catch (error) {
            toast('无法读取 FinXScope 底座：' + error.message, true);
        }
    }

    /* ---------------- status / mode / helpers ---------------- */

    async function loadMode() {
        try {
            const data = await api('/api/finxscope/mode');
            applyMode(data.mode);
        } catch (error) {
            applyMode(state.mode);
        }
    }

    function applyMode(mode) {
        const normalized = mode === 'normal' ? 'normal' : 'finxscope';
        state.mode = normalized;
        const enabled = normalized === 'finxscope';
        $('.app').classList.toggle('mode-normal', !enabled);
        const toggle = $('#mode-toggle');
        toggle.classList.toggle('normal', !enabled);
        toggle.setAttribute('aria-checked', String(enabled));
        toggle.title = enabled
            ? '当前：FinXScope 模式（点击切换到普通模式）'
            : '当前：普通模式（点击切换到 FinXScope 模式）';
        $('#mode-label').textContent = enabled ? 'FinXScope 模式' : '普通模式';
    }

    async function toggleMode() {
        if (state.modeBusy) {
            return;
        }
        if (state.streaming) {
            toast('请等待当前回复结束后再切换模式');
            return;
        }
        const toggle = $('#mode-toggle');
        state.modeBusy = true;
        toggle.disabled = true;
        const target = state.mode === 'finxscope' ? 'normal' : 'finxscope';
        try {
            const data = await api('/api/finxscope/mode', {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify({ mode: target }),
            });
            applyMode(data.mode);
            toast(data.mode === 'finxscope' ? '已切换到 FinXScope 模式' : '已切换到普通模式');
            await Promise.all([loadFinXScope(), loadStatus(), loadSkills()]);
        } catch (error) {
            toast('模式切换失败：' + error.message, true);
        } finally {
            state.modeBusy = false;
            toggle.disabled = false;
        }
    }

    async function loadStatus() {
        try {
            const status = await api('/api/status');
            $('#model-name').textContent = status.model || 'unknown';
            $('#model-pill').title = `skills: ${status.skills} · mcp tools: ${status.mcpTools}`;
        } catch (error) {
            $('#model-name').textContent = 'offline';
        }
    }

    async function api(url, options = {}) {
        const headers = new Headers(options.headers || {});
        if (!headers.has('X-User-Id')) {
            headers.set('X-User-Id', state.userId);
        }
        const response = await fetch(url, { ...options, headers });
        if (!response.ok) {
            let message = response.statusText || ('HTTP ' + response.status);
            try {
                const payload = await response.json();
                message = payload.message || payload.error || message;
            } catch (ignored) { /* not json */ }
            throw new Error(message);
        }
        if (response.status === 204) {
            return null;
        }
        return response.json();
    }

    function openModal(title, html) {
        $('#modal-title').textContent = title;
        $('#modal-body').innerHTML = html;
        $('#modal').hidden = false;
    }

    function closeModal() {
        $('#modal').hidden = true;
    }

    let toastTimer;
    function toast(message, isError = false) {
        const element = $('#toast');
        element.textContent = message;
        element.classList.toggle('error', isError);
        element.hidden = false;
        clearTimeout(toastTimer);
        toastTimer = setTimeout(() => {
            element.hidden = true;
        }, 2800);
    }

    function kindLabel(kind) {
        switch (kind) {
            case 'PDF': return 'PDF';
            case 'DOCX': return 'DOC';
            case 'XLSX': return 'XLS';
            case 'IMAGE': return 'IMG';
            case 'TEXT': return 'TXT';
            default: return 'BIN';
        }
    }

    function formatSize(bytes) {
        if (bytes < 1024) {
            return bytes + ' B';
        }
        if (bytes < 1024 * 1024) {
            return (bytes / 1024).toFixed(1) + ' KB';
        }
        return (bytes / (1024 * 1024)).toFixed(1) + ' MB';
    }

    function formatToolArgs(raw) {
        if (!raw) {
            return '';
        }
        try {
            const parsed = JSON.parse(raw);
            const parts = [];
            for (const [key, value] of Object.entries(parsed)) {
                const text = typeof value === 'string' ? value : JSON.stringify(value);
                parts.push(`${key}=${text}`);
            }
            const joined = parts.join(' ');
            return joined.length > 80 ? joined.slice(0, 80) + '…' : joined;
        } catch (error) {
            return String(raw).slice(0, 80);
        }
    }

    function renderMarkdown(source) {
        if (!source) {
            return '';
        }
        const segments = String(source).split('```');
        return segments.map((segment, index) => {
            if (index % 2 === 1) {
                const newline = segment.indexOf('\n');
                const code = newline >= 0 ? segment.slice(newline + 1) : segment;
                return `<pre><code>${escapeHtml(code.replace(/\n$/, ''))}</code></pre>`;
            }
            let html = escapeHtml(segment);
            html = html.replace(/`([^`\n]+)`/g, '<code>$1</code>');
            html = html.replace(/\*\*([^*\n]+)\*\*/g, '<strong>$1</strong>');
            html = html.replace(/\[([^\]\n]+)\]\((https?:\/\/[^\s)]+)\)/g,
                '<a href="$2" target="_blank" rel="noopener noreferrer">$1</a>');
            html = html.replace(/^### (.+)$/gm, '<h3>$1</h3>');
            html = html.replace(/^## (.+)$/gm, '<h2>$1</h2>');
            html = html.replace(/(^|\n)((?:- .*(?:\n|$))+)/g, (match, prefix, block) => {
                const items = block.trim().split('\n')
                    .map(line => `<li>${line.replace(/^- /, '')}</li>`)
                    .join('');
                return prefix + '<ul>' + items + '</ul>';
            });
            return html.replace(/\n/g, '<br>');
        }).join('');
    }

    function escapeHtml(value) {
        return String(value).replace(/[&<>"']/g, character => ({
            '&': '&amp;',
            '<': '&lt;',
            '>': '&gt;',
            '"': '&quot;',
            "'": '&#39;',
        }[character]));
    }

    function newThreadId() {
        const random = (crypto.randomUUID ? crypto.randomUUID() : Math.random().toString(36).slice(2))
            .replace(/-/g, '');
        return 'web-' + random;
    }

    function loadThreadId() {
        const stored = localStorage.getItem('agentStudio.threadId');
        if (stored && /^[A-Za-z0-9_-]{1,64}$/.test(stored)) {
            return stored;
        }
        const created = newThreadId();
        localStorage.setItem('agentStudio.threadId', created);
        return created;
    }

    function saveThreadId(threadId) {
        localStorage.setItem('agentStudio.threadId', threadId);
    }

    function loadUserId() {
        const stored = localStorage.getItem('agentStudio.userId');
        if (stored && /^[A-Za-z0-9_-]{1,64}$/.test(stored)) {
            return stored;
        }
        const random = (crypto.randomUUID ? crypto.randomUUID() : Math.random().toString(36).slice(2))
            .replace(/-/g, '');
        const created = 'user-' + random.slice(0, 12);
        localStorage.setItem('agentStudio.userId', created);
        return created;
    }

    function updateSessionLabel() {
        $('#session-label').textContent = '会话 ' + state.threadId.slice(-6);
    }
})();
