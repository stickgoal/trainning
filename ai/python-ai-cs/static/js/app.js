/**
 * 蜗牛学苑 AI 咨询助手 — 前端交互逻辑（Vue 3 选项式 API）
 *
 * 对接的后端接口（全部）：
 *   GET    /api/health                          运行状态自检（顶栏徽标 + 运维面板）
 *   POST   /api/chat                            政策问答（单轮，返回引用来源）
 *   POST   /api/assistant/chat                  智能助手（政策 + 工具 + 多轮记忆）
 *   DELETE /api/assistant/conversation          重置会话（「重新开始」）
 *   GET    /api/assistant/conversation/status   活跃会话数（运维面板）
 *   POST   /api/admin/knowledge/documents         上传知识文档（运维面板，FormData 直传）
 *   DELETE /api/admin/knowledge/documents/{docKey} 删除知识文档（运维面板，三处清理）
 *   POST   /api/admin/knowledge/reload          重建知识库（运维面板，需确认）
 *   GET    /api/admin/knowledge/documents       已登记知识文档（运维面板）
 * （另有 POST /api/admin/knowledge/documents/import 目录批量导入，一次性迁移用，见 ARCHITECTURE.md 第十三章）
 *
 * 设计要点：
 *   - 统一响应结构 ApiResponse{code,message,data}，code !== 200 一律抛错由界面提示；
 *   - 预约单等工具副作用（sideEffects）原样展示，不采信模型转述（与后端设计约定一致）；
 *   - markdown 为自研白名单渲染：先转义 HTML 再套格式，防止模型输出注入；
 *   - 会话 ID 前端生成并持久化到 localStorage，刷新页面后多轮上下文不丢失；
 *   - apiBase 可覆盖（file:// 直开 / 前后端分离部署时使用）。
 */
(function () {
  'use strict';

  // CDN 加载失败时由 index.html 的兜底脚本提示，这里静默退出
  if (!window.Vue || !window.ElementPlus) return;

  var ElMessage = ElementPlus.ElMessage;

  var LS_BASE = 'rag.apiBase';
  var LS_CONV = 'rag.conversationId';

  /** 工具名 → 中文标签（用于消息底部展示本轮触发的工具） */
  var TOOL_LABELS = {
    checkAvailability: '查询可预约时间',
    createAppointment: '创建预约单',
    queryMyAppointments: '查询我的预约',
    queryLearningStatus: '查询学习情况'
  };

  /** 生成 UUID（优先 crypto.randomUUID，降级手搓） */
  function uuid() {
    if (window.crypto && window.crypto.randomUUID) return window.crypto.randomUUID();
    return 'xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx'.replace(/[xy]/g, function (c) {
      var r = (Math.random() * 16) | 0;
      return (c === 'x' ? r : (r & 0x3) | 0x8).toString(16);
    });
  }

  function escapeHtml(s) {
    return String(s)
      .replace(/&/g, '&amp;')
      .replace(/</g, '&lt;')
      .replace(/>/g, '&gt;')
      .replace(/"/g, '&quot;');
  }

  /** 行内渲染：代码段（占位保护）→ 加粗 → 引用角标 → 链接 → 还原代码段 */
  function renderInline(line) {
    var codes = [];
    var text = escapeHtml(line).replace(/`([^`]+)`/g, function (m, c) {
      codes.push(c);
      return '\u0000C' + (codes.length - 1) + '\u0000';
    });
    text = text.replace(/\*\*([^*]+)\*\*/g, '<strong>$1</strong>');
    text = text.replace(/\[(\d{1,2})\]/g, function (m, n) {
      return '<span class="cite-chip" data-n="' + n + '">[' + n + ']</span>';
    });
    text = text.replace(/(https?:\/\/[^\s<]+)/g, '<a href="$1" target="_blank" rel="noopener noreferrer">$1</a>');
    text = text.replace(/\u0000C(\d+)\u0000/g, function (m, i) {
      return '<code>' + codes[Number(i)] + '</code>';
    });
    return text;
  }

  /**
   * 极简 markdown 渲染（白名单，防注入）：
   * 支持段落、有序/无序列表、行内代码、加粗、链接、[n] 引用角标；不支持标题/表格/图片，
   * 未覆盖的语法按纯文本展示——模型输出以文字和列表为主，够用且安全。
   */
  function renderMarkdown(text) {
    if (!text) return '';
    var lines = String(text).split(/\r?\n/);
    var html = '';
    var paragraph = [];
    var list = null; // { type: 'ul' | 'ol', items: [] }

    function flushParagraph() {
      if (paragraph.length) {
        html += '<p>' + paragraph.map(renderInline).join('<br>') + '</p>';
        paragraph = [];
      }
    }
    function flushList() {
      if (!list) return;
      var tag = list.type;
      html += '<' + tag + '>' + list.items.map(function (i) { return '<li>' + i + '</li>'; }).join('') + '</' + tag + '>';
      list = null;
    }

    lines.forEach(function (raw) {
      var line = raw.replace(/\s+$/, '');
      var ul = line.match(/^\s*[-*•]\s+(.*)$/);
      var ol = line.match(/^\s*\d+[.、]\s+(.*)$/);
      if (ul) {
        flushParagraph();
        if (!list || list.type !== 'ul') { flushList(); list = { type: 'ul', items: [] }; }
        list.items.push(renderInline(ul[1]));
      } else if (ol) {
        flushParagraph();
        if (!list || list.type !== 'ol') { flushList(); list = { type: 'ol', items: [] }; }
        list.items.push(renderInline(ol[1]));
      } else if (line.trim() === '') {
        flushParagraph();
        flushList();
      } else {
        flushList();
        paragraph.push(line);
      }
    });
    flushParagraph();
    flushList();
    return html;
  }

  var app = Vue.createApp({
    data: function () {
      return {
        mode: 'assistant',        // assistant=智能助手（全能力） / policy=政策问答（单轮）
        messages: [],
        seq: 0,                   // 消息自增 ID（用于引用定位锚点）
        inputText: '',
        sending: false,
        conversationId: null,     // 助手模式会话 ID（前端生成，服务端以此为记忆维度）
        health: null,             // /api/health 数据
        healthError: '',
        opsDrawer: false,
        settingsVisible: false,
        docFormatVisible: false,
        // 文档格式对话框中展示的可复制模板（与 docs/POLICY_DOC_FORMAT.md 第 6 节保持一致）
        docFormatTemplate:
          '---\n' +
          'docKey: policy-xx-subject\n' +
          'title: 文档标题\n' +
          'category: 课程体系          # 从受控词表选取\n' +
          'version: 1.0.0\n' +
          'effectiveDate: 2026-09-01\n' +
          'summary: 一句话摘要（推荐）\n' +
          'tags: 标签1, 标签2          # 可选\n' +
          '---\n' +
          '\n' +
          '# 文档标题\n' +
          '\n' +
          '## 一、概述\n' +
          '……\n' +
          '\n' +
          '## 二、适用对象\n' +
          '……\n' +
          '\n' +
          '## 三、政策内容\n' +
          '每条自包含（主语 + 条件 + 结论），关键数字写全。\n' +
          '\n' +
          '## 四、常见问题\n' +
          '……\n' +
          '\n' +
          '## 五、联系方式\n' +
          '……',
        apiBase: window.localStorage.getItem(LS_BASE) || '',
        apiBaseDraft: window.localStorage.getItem(LS_BASE) || '',
        docs: [],                 // 已登记知识文档
        ingestResult: null,       // 最近一次知识库重建结果
        reloading: false,
        uploading: false,         // 文档上传中
        sessions: null,           // 服务端活跃会话数
        _timer: null
      };
    },

    computed: {
      suggestions: function () {
        return this.mode === 'assistant'
          ? ['我想预约到校咨询', '我想预约上门沟通', '退费政策是怎样的？', '学苑有哪些课程方向？']
          : ['蜗牛学苑有哪些课程方向？', 'Java+AI 智能体开发课程介绍', '嵌入式+车载开发学什么？', '车载测试课程内容'];
      },
      healthState: function () {
        if (this.healthError || !this.health) return 'bad';
        if (this.health.chatModel !== 'configured' || this.health.embeddingModel !== 'configured') return 'warn';
        return 'ok';
      },
      healthLabel: function () {
        return { ok: '服务正常', warn: '模型未配置', bad: '服务未连接' }[this.healthState];
      },
      healthTip: function () {
        if (this.healthState === 'bad') return this.healthError || '无法连接后端服务';
        if (this.healthState === 'warn') return '对话/嵌入模型未配置，LLM 相关接口不可用';
        return this.health ? this.health.phase + ' · ' + (this.health.activeProfiles || []).join(',') : '';
      }
    },

    mounted: function () {
      var self = this;
      this.conversationId = window.localStorage.getItem(LS_CONV) || null;
      if (this.mode === 'assistant' && !this.conversationId) {
        this.conversationId = uuid();
        this.persistConversation();
      }
      this.loadHealth();
      // 后台轻量轮询健康状态（60s），失败不弹提示
      this._timer = window.setInterval(function () { self.loadHealth(); }, 60000);
      this.focusInput();
    },

    beforeUnmount: function () {
      if (this._timer) window.clearInterval(this._timer);
    },

    methods: {
      /* ---------- 基础请求 ---------- */

      apiUrl: function (path) {
        return (this.apiBase || '') + path;
      },

      /** 统一请求：解析 ApiResponse，code!==200 或网络错误均抛错 */
      api: async function (path, options) {
        var res = await fetch(this.apiUrl(path), Object.assign({
          headers: { 'Content-Type': 'application/json' }
        }, options || {}));
        var payload = null;
        try { payload = await res.json(); } catch (e) { /* 非 JSON 响应 */ }
        if (!res.ok || !payload || payload.code !== 200) {
          throw new Error((payload && payload.message) || ('HTTP ' + res.status));
        }
        return payload.data;
      },

      /* ---------- 对话 ---------- */

      send: async function () {
        var q = (this.inputText || '').trim();
        if (!q || this.sending) return;
        this.inputText = '';
        var self = this;
        this.$nextTick(function () { self.autoGrow(); });

        this.messages.push({ id: ++this.seq, role: 'user', content: q });
        var pending = { id: ++this.seq, role: 'ai', content: '', pending: true };
        this.messages.push(pending);
        this.sending = true;
        this.scrollToBottom(true);

        try {
          if (this.mode === 'assistant') {
            if (!this.conversationId) {
              this.conversationId = uuid();
              this.persistConversation();
            }
            var d = await this.api('/api/assistant/chat', {
              method: 'POST',
              body: JSON.stringify({ question: q, conversationId: this.conversationId })
            });
            if (d.conversationId) {
              this.conversationId = d.conversationId;
              this.persistConversation();
            }
            pending.content = d.answer || '';
            pending.sideEffects = d.sideEffects || [];
            pending.toolsInvoked = d.toolsInvoked || [];
            pending.totalMs = d.totalMs;
          } else {
            var p = await this.api('/api/chat', {
              method: 'POST',
              body: JSON.stringify({ question: q })
            });
            pending.content = p.answer || '';
            pending.sources = p.sources || [];
            pending.retrieveMs = p.retrieveMs;
            pending.generateMs = p.generateMs;
            pending.totalMs = p.totalMs;
          }
          pending.pending = false;
        } catch (e) {
          pending.pending = false;
          pending.error = e.message || '请求失败，请稍后重试';
        } finally {
          this.sending = false;
          this.bindCitations();
          this.scrollToBottom(true);
          this.focusInput();
        }
      },

      quickAsk: function (text) {
        this.inputText = text;
        this.send();
      },

      onInputKeydown: function (e) {
        if (e.key === 'Enter' && !e.shiftKey) {
          e.preventDefault();
          this.send();
        }
      },

      autoGrow: function () {
        var el = this.$refs.inputEl;
        if (!el) return;
        el.style.height = 'auto';
        el.style.height = Math.min(el.scrollHeight, 120) + 'px';
      },

      onModeChange: function () {
        // 两条链路能力不同，切换时清空消息列表；助手会话 ID 保留（服务端记忆仍在）
        this.messages = [];
        if (this.mode === 'assistant' && !this.conversationId) {
          this.conversationId = uuid();
          this.persistConversation();
        }
        this.focusInput();
      },

      resetConversation: async function () {
        var cid = this.conversationId;
        this.messages = [];
        if (this.mode === 'assistant') {
          this.conversationId = uuid();
          this.persistConversation();
        } else {
          this.conversationId = null;
          window.localStorage.removeItem(LS_CONV);
        }
        if (cid) {
          try {
            await this.api('/api/assistant/conversation?conversationId=' + encodeURIComponent(cid), { method: 'DELETE' });
            ElMessage.success('已重置会话，开始新的对话');
          } catch (e) {
            ElMessage.warning('本地会话已清空（服务端重置失败：' + e.message + '）');
          }
        } else {
          ElMessage.success('已开始新的对话');
        }
      },

      persistConversation: function () {
        if (this.conversationId) window.localStorage.setItem(LS_CONV, this.conversationId);
      },

      /* ---------- 运维面板 ---------- */

      loadHealth: async function () {
        try {
          this.health = await this.api('/api/health');
          this.healthError = '';
        } catch (e) {
          this.health = null;
          this.healthError = e.message || '连接失败';
        }
      },

      loadSessions: async function () {
        try {
          var d = await this.api('/api/assistant/conversation/status');
          this.sessions = d.activeSessions;
        } catch (e) {
          this.sessions = null;
        }
      },

      loadDocs: async function () {
        try {
          this.docs = (await this.api('/api/admin/knowledge/documents')) || [];
        } catch (e) {
          this.docs = [];
          ElMessage.error('加载知识文档失败：' + e.message);
        }
      },

      /**
       * 上传知识文档（el-upload 的 http-request 自定义实现）
       * FormData 直传：不能设置 Content-Type，浏览器会自动带上 boundary
       */
      uploadDoc: async function (option) {
        var form = new FormData();
        form.append('file', option.file);
        this.uploading = true;
        try {
          var res = await fetch(this.apiUrl('/api/admin/knowledge/documents'), {
            method: 'POST',
            body: form
          });
          var payload = null;
          try { payload = await res.json(); } catch (e) { /* 非 JSON 响应 */ }
          if (!res.ok || !payload || payload.code !== 200) {
            throw new Error((payload && payload.message) || ('HTTP ' + res.status));
          }
          ElMessage.success('已上传 ' + payload.data.fileName + '，重建知识库后生效');
          this.loadDocs();
        } catch (e) {
          ElMessage.error('上传失败：' + e.message);
        } finally {
          this.uploading = false;
        }
      },

      /** 删除知识文档（存储文件 + 向量 + 登记记录三处清理，弹窗确认后执行） */
      deleteDoc: async function (docKey) {
        try {
          await this.api('/api/admin/knowledge/documents/' + encodeURIComponent(docKey),
            { method: 'DELETE' });
          ElMessage.success('已删除：' + docKey);
          this.loadDocs();
        } catch (e) {
          ElMessage.error('删除失败：' + e.message);
        }
      },

      reloadKnowledge: async function () {
        this.reloading = true;
        try {
          this.ingestResult = await this.api('/api/admin/knowledge/reload', { method: 'POST' });
          ElMessage.success('知识库重建完成');
          this.loadDocs();
          this.loadSessions();
        } catch (e) {
          ElMessage.error('知识库重建失败：' + e.message);
        } finally {
          this.reloading = false;
        }
      },

      onOpsOpen: function () {
        this.loadHealth();
        this.loadSessions();
        this.loadDocs();
      },

      /* ---------- 设置 ---------- */

      openSettings: function () {
        this.apiBaseDraft = this.apiBase;
        this.settingsVisible = true;
      },

      openDocFormat: function () {
        this.docFormatVisible = true;
      },

      saveSettings: function () {
        var base = (this.apiBaseDraft || '').trim().replace(/\/+$/, '');
        this.apiBase = base;
        if (base) window.localStorage.setItem(LS_BASE, base);
        else window.localStorage.removeItem(LS_BASE);
        this.apiBaseDraft = base;
        this.settingsVisible = false;
        this.loadHealth();
        ElMessage.success(base ? '接口地址已设置为 ' + base : '已恢复同源模式');
      },

      /* ---------- 工具函数 ---------- */

      toolLabel: function (t) {
        return TOOL_LABELS[t] || t;
      },

      shortId: function (id) {
        return id ? id.substring(0, 8) + '…' : '—';
      },

      formatTime: function (v) {
        if (!v) return '—';
        if (Array.isArray(v)) {
          var p = function (x) { return String(x).padStart(2, '0'); };
          return v[0] + '-' + p(v[1]) + '-' + p(v[2]) + ' ' + p(v[3]) + ':' + p(v[4]);
        }
        return String(v).replace('T', ' ').substring(0, 16);
      },

      copyText: function (text) {
        if (!text) return;
        var done = function () { ElMessage.success('已复制：' + text); };
        var fallback = function () {
          var ta = document.createElement('textarea');
          ta.value = text;
          ta.style.position = 'fixed';
          ta.style.opacity = '0';
          document.body.appendChild(ta);
          ta.select();
          try { document.execCommand('copy'); done(); } catch (e) { ElMessage.error('复制失败，请手动选择复制'); }
          document.body.removeChild(ta);
        };
        if (navigator.clipboard && navigator.clipboard.writeText) {
          navigator.clipboard.writeText(text).then(done, fallback);
        } else {
          fallback();
        }
      },

      renderMarkdown: renderMarkdown,

      /** 给渲染出的 [n] 角标绑定点击 → 定位并高亮对应来源 */
      bindCitations: function () {
        var self = this;
        this.$nextTick(function () {
          document.querySelectorAll('.cite-chip[data-n]').forEach(function (el) {
            if (el.__bound) return;
            el.__bound = true;
            el.addEventListener('click', function () {
              var row = el.closest('.msg-row');
              if (!row) return;
              var mid = Number(row.getAttribute('data-mid'));
              var n = Number(el.getAttribute('data-n'));
              var msg = self.messages.find(function (m) { return m.id === mid; });
              if (msg) self.jumpToSource(msg, n);
            });
          });
        });
      },

      jumpToSource: function (msg, n) {
        var el = document.getElementById('src-' + msg.id + '-' + n);
        if (!el) return;
        el.classList.add('flash');
        el.scrollIntoView({ behavior: 'smooth', block: 'center' });
        window.setTimeout(function () { el.classList.remove('flash'); }, 1800);
      },

      scrollToBottom: function (force) {
        var self = this;
        this.$nextTick(function () {
          var el = self.$refs.scrollEl;
          if (!el) return;
          var nearBottom = el.scrollHeight - el.scrollTop - el.clientHeight < 140;
          if (force || nearBottom) el.scrollTop = el.scrollHeight;
        });
      },

      focusInput: function () {
        var self = this;
        this.$nextTick(function () {
          if (self.$refs.inputEl) self.$refs.inputEl.focus();
        });
      }
    }
  });

  // 全局注册 Element Plus 图标（IIFE 构建暴露 ElementPlusIconsVue）
  if (window.ElementPlusIconsVue) {
    Object.keys(ElementPlusIconsVue).forEach(function (name) {
      app.component(name, ElementPlusIconsVue[name]);
    });
  }

  app.use(ElementPlus, { locale: ElementPlusLocaleZhCn });
  app.mount('#app');
})();
