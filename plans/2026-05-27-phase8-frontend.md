# Phase 8: 前端界面 实现计划

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 创建Web前端界面，包括聊天界面、解决方案展示界面、知识库管理界面。

**Architecture:** 使用简单的HTML + JavaScript + CSS，通过SSE实现流式对话，无需构建工具。

**Tech Stack:** HTML5, JavaScript, CSS, SSE

---

## 文件结构

```
src/main/resources/static/
├── index.html                        # 主页面
├── css/
│   └── style.css                     # 样式文件
├── js/
│   ├── app.js                        # 主应用逻辑
│   ├── chat.js                       # 对话模块
│   ├── solution.js                   # 方案展示模块
│   └── knowledge.js                  # 知识库管理模块
└── favicon.ico                       # 图标
```

---

## Task 1: 创建主HTML页面

**Files:**
- Create: `src/main/resources/static/index.html`

- [ ] **Step 1: 创建index.html**

```html
<!DOCTYPE html>
<html lang="zh-CN">
<head>
    <meta charset="UTF-8">
    <meta name="viewport" content="width=device-width, initial-scale=1.0">
    <title>智能技术支持助手</title>
    <link rel="stylesheet" href="/css/style.css">
</head>
<body>
    <div class="container">
        <!-- 顶部导航 -->
        <header class="header">
            <h1>智能技术支持助手</h1>
            <div class="user-info">
                <span id="username"></span>
                <button id="logout-btn" class="btn-secondary">退出</button>
            </div>
        </header>
        
        <!-- 主内容区 -->
        <main class="main-content">
            <!-- 左侧会话列表 -->
            <aside class="sidebar">
                <div class="sidebar-header">
                    <input type="text" id="search-conversation" placeholder="搜索会话..." class="search-input">
                    <button id="new-conversation-btn" class="btn-primary">新建会话</button>
                </div>
                <div class="conversation-list" id="conversation-list">
                    <!-- 会话列表动态加载 -->
                </div>
            </aside>
            
            <!-- 右侧对话区 -->
            <section class="chat-area">
                <!-- 对话消息区 -->
                <div class="messages-container" id="messages-container">
                    <!-- 消息动态加载 -->
                </div>
                
                <!-- 方案展示区 -->
                <div class="solution-panel" id="solution-panel" style="display: none;">
                    <!-- 解决方案动态加载 -->
                </div>
                
                <!-- 输入区 -->
                <div class="input-area">
                    <textarea id="message-input" placeholder="输入消息...例如：PROJ-123单号，数据库报错了" rows="3"></textarea>
                    <button id="send-btn" class="btn-primary">发送</button>
                </div>
            </section>
        </main>
    </div>
    
    <!-- 登录模态框 -->
    <div class="modal" id="login-modal">
        <div class="modal-content">
            <h2>登录</h2>
            <form id="login-form">
                <input type="text" id="login-username" placeholder="用户名" required>
                <input type="password" id="login-password" placeholder="密码" required>
                <button type="submit" class="btn-primary">登录</button>
            </form>
        </div>
    </div>
    
    <script src="/js/app.js"></script>
    <script src="/js/chat.js"></script>
    <script src="/js/solution.js"></script>
</body>
</html>
```

- [ ] **Step 2: 提交变更**

```bash
mkdir -p src/main/resources/static/css src/main/resources/static/js
git add src/main/resources/static/index.html
git commit -m "feat: add main HTML page"
```

---

## Task 2: 创建CSS样式

**Files:**
- Create: `src/main/resources/static/css/style.css`

- [ ] **Step 1: 创建style.css**

```css
* {
    margin: 0;
    padding: 0;
    box-sizing: border-box;
}

body {
    font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, sans-serif;
    background-color: #f5f5f5;
}

.container {
    height: 100vh;
    display: flex;
    flex-direction: column;
}

.header {
    background: #2c3e50;
    color: white;
    padding: 1rem 2rem;
    display: flex;
    justify-content: space-between;
    align-items: center;
}

.header h1 {
    font-size: 1.5rem;
}

.user-info {
    display: flex;
    gap: 1rem;
    align-items: center;
}

.main-content {
    flex: 1;
    display: flex;
    overflow: hidden;
}

.sidebar {
    width: 300px;
    background: #ecf0f1;
    display: flex;
    flex-direction: column;
}

.sidebar-header {
    padding: 1rem;
    display: flex;
    gap: 0.5rem;
}

.search-input {
    flex: 1;
    padding: 0.5rem;
    border: 1px solid #ddd;
    border-radius: 4px;
}

.conversation-list {
    flex: 1;
    overflow-y: auto;
    padding: 0.5rem;
}

.conversation-item {
    padding: 1rem;
    border-radius: 8px;
    margin-bottom: 0.5rem;
    background: white;
    cursor: pointer;
    transition: background 0.2s;
}

.conversation-item:hover {
    background: #3498db;
    color: white;
}

.conversation-item.active {
    background: #3498db;
    color: white;
}

.chat-area {
    flex: 1;
    display: flex;
    flex-direction: column;
    background: white;
}

.messages-container {
    flex: 1;
    overflow-y: auto;
    padding: 1rem;
}

.message {
    margin-bottom: 1rem;
    max-width: 80%;
}

.message.user {
    align-self: flex-end;
    background: #3498db;
    color: white;
    padding: 1rem;
    border-radius: 8px;
}

.message.assistant {
    align-self: flex-start;
    background: #ecf0f1;
    padding: 1rem;
    border-radius: 8px;
}

.solution-panel {
    padding: 1rem;
    border-top: 1px solid #ddd;
    background: #f9f9f9;
}

.solution-header {
    display: flex;
    justify-content: space-between;
    align-items: center;
    margin-bottom: 1rem;
}

.step-list {
    margin-bottom: 1rem;
}

.step-item {
    display: flex;
    align-items: flex-start;
    padding: 1rem;
    border: 1px solid #ddd;
    border-radius: 8px;
    margin-bottom: 0.5rem;
    background: white;
}

.step-checkbox {
    margin-right: 1rem;
}

.step-content {
    flex: 1;
}

.step-header {
    font-weight: bold;
    margin-bottom: 0.5rem;
}

.step-meta {
    font-size: 0.85rem;
    color: #666;
}

.step-risk-low { color: #27ae60; }
.step-risk-medium { color: #f39c12; }
.step-risk-high { color: #e74c3c; }

.input-area {
    padding: 1rem;
    border-top: 1px solid #ddd;
    display: flex;
    gap: 0.5rem;
}

#message-input {
    flex: 1;
    padding: 0.5rem;
    border: 1px solid #ddd;
    border-radius: 4px;
    resize: none;
}

.btn-primary {
    padding: 0.75rem 1.5rem;
    background: #3498db;
    color: white;
    border: none;
    border-radius: 4px;
    cursor: pointer;
}

.btn-secondary {
    padding: 0.75rem 1.5rem;
    background: #95a5a6;
    color: white;
    border: none;
    border-radius: 4px;
    cursor: pointer;
}

.btn-success {
    background: #27ae60;
}

.btn-danger {
    background: #e74c3c;
}

.modal {
    display: none;
    position: fixed;
    top: 0;
    left: 0;
    width: 100%;
    height: 100%;
    background: rgba(0,0,0,0.5);
    justify-content: center;
    align-items: center;
}

.modal.active {
    display: flex;
}

.modal-content {
    background: white;
    padding: 2rem;
    border-radius: 8px;
    width: 400px;
}

.modal-content h2 {
    margin-bottom: 1rem;
}

.modal-content form {
    display: flex;
    flex-direction: column;
    gap: 0.5rem;
}

.modal-content input {
    padding: 0.75rem;
    border: 1px solid #ddd;
    border-radius: 4px;
}
```

- [ ] **Step 2: 提交变更**

```bash
git add src/main/resources/static/css/style.css
git commit -m "feat: add CSS styles"
```

---

## Task 3: 创建主应用JS

**Files:**
- Create: `src/main/resources/static/js/app.js`

- [ ] **Step 1: 创建app.js**

```javascript
// 主应用逻辑
const App = {
    token: localStorage.getItem('token'),
    userId: localStorage.getItem('userId'),
    username: localStorage.getItem('username'),
    currentConversationId: null,
    
    init() {
        if (!this.token) {
            this.showLoginModal();
        } else {
            this.hideLoginModal();
            this.loadUserInfo();
            this.loadConversations();
        }
        
        this.bindEvents();
    },
    
    bindEvents() {
        // 登录表单
        document.getElementById('login-form').addEventListener('submit', async (e) => {
            e.preventDefault();
            await this.login();
        });
        
        // 退出按钮
        document.getElementById('logout-btn').addEventListener('click', () => {
            this.logout();
        });
        
        // 新建会话
        document.getElementById('new-conversation-btn').addEventListener('click', async () => {
            await this.createConversation();
        });
    },
    
    async login() {
        const username = document.getElementById('login-username').value;
        const password = document.getElementById('login-password').value;
        
        try {
            const response = await fetch('/api/auth/login', {
                method: 'POST',
                headers: {'Content-Type': 'application/json'},
                body: JSON.stringify({username, password})
            });
            
            const data = await response.json();
            
            if (response.ok) {
                this.token = data.token;
                this.userId = data.userId;
                this.username = data.username;
                
                localStorage.setItem('token', data.token);
                localStorage.setItem('userId', data.userId);
                localStorage.setItem('username', data.username);
                
                this.hideLoginModal();
                this.loadUserInfo();
                this.loadConversations();
            } else {
                alert('登录失败: ' + data.message);
            }
        } catch (error) {
            alert('登录失败: ' + error.message);
        }
    },
    
    logout() {
        localStorage.removeItem('token');
        localStorage.removeItem('userId');
        localStorage.removeItem('username');
        this.token = null;
        this.showLoginModal();
    },
    
    showLoginModal() {
        document.getElementById('login-modal').classList.add('active');
    },
    
    hideLoginModal() {
        document.getElementById('login-modal').classList.remove('active');
    },
    
    loadUserInfo() {
        document.getElementById('username').textContent = this.username;
    },
    
    async loadConversations() {
        try {
            const response = await fetch('/api/conversation/list', {
                headers: {'Authorization': 'Bearer ' + this.token}
            });
            
            const conversations = await response.json();
            this.renderConversationList(conversations);
        } catch (error) {
            console.error('加载会话列表失败:', error);
        }
    },
    
    renderConversationList(conversations) {
        const listEl = document.getElementById('conversation-list');
        listEl.innerHTML = '';
        
        conversations.forEach(conv => {
            const itemEl = document.createElement('div');
            itemEl.className = 'conversation-item';
            itemEl.dataset.id = conv.id;
            itemEl.innerHTML = `
                <div class="conv-title">${conv.title || '新会话'}</div>
                <div class="conv-jira">${conv.jiraId || ''}</div>
            `;
            
            itemEl.addEventListener('click', () => {
                this.selectConversation(conv.id);
            });
            
            listEl.appendChild(itemEl);
        });
    },
    
    async createConversation() {
        try {
            const response = await fetch('/api/conversation/create', {
                method: 'POST',
                headers: {'Authorization': 'Bearer ' + this.token}
            });
            
            const conversationId = await response.json();
            this.currentConversationId = conversationId;
            this.loadConversations();
        } catch (error) {
            console.error('创建会话失败:', error);
        }
    },
    
    async selectConversation(conversationId) {
        this.currentConversationId = conversationId;
        
        // 更新UI选中状态
        document.querySelectorAll('.conversation-item').forEach(item => {
            item.classList.remove('active');
            if (item.dataset.id === conversationId) {
                item.classList.add('active');
            }
        });
        
        // 加载消息
        await Chat.loadMessages(conversationId);
    }
};

// 初始化应用
document.addEventListener('DOMContentLoaded', () => {
    App.init();
});
```

- [ ] **Step 2: 提交变更**

```bash
git add src/main/resources/static/js/app.js
git commit -m "feat: add main app JavaScript"
```

---

## Task 4: 创建对话模块JS

**Files:**
- Create: `src/main/resources/static/js/chat.js`

- [ ] **Step 1: 创建chat.js**

```javascript
// 对话模块
const Chat = {
    eventSource: null,
    
    bindEvents() {
        // 发送按钮
        document.getElementById('send-btn').addEventListener('click', () => {
            this.sendMessage();
        });
        
        // 输入框Enter键
        document.getElementById('message-input').addEventListener('keypress', (e) => {
            if (e.key === 'Enter' && !e.shiftKey) {
                e.preventDefault();
                this.sendMessage();
            }
        });
    },
    
    sendMessage() {
        const inputEl = document.getElementById('message-input');
        const message = inputEl.value.trim();
        
        if (!message) return;
        if (!App.currentConversationId) {
            App.createConversation().then(() => this.sendMessage());
            return;
        }
        
        // 显示用户消息
        this.addMessage('user', message);
        inputEl.value = '';
        
        // 开始SSE流式接收
        this.startStream(message);
    },
    
    startStream(message) {
        // 显示助手消息容器
        const assistantEl = this.addMessage('assistant', '');
        
        // 创建EventSource
        const url = '/api/chat/stream?conversationId=' + App.currentConversationId + '&message=' + encodeURIComponent(message);
        
        fetch('/api/chat/stream', {
            method: 'POST',
            headers: {
                'Content-Type': 'application/json',
                'Authorization': 'Bearer ' + App.token
            },
            body: JSON.stringify({
                conversationId: App.currentConversationId,
                message: message
            })
        }).then(response => {
            const reader = response.body.getReader();
            const decoder = new TextDecoder();
            
            let buffer = '';
            
            const readChunk = () => {
                reader.read().then(({done, value}) => {
                    if (done) {
                        return;
                    }
                    
                    buffer += decoder.decode(value, {stream: true});
                    
                    // 解析SSE消息
                    const lines = buffer.split('\n\n');
                    buffer = lines.pop(); // 保留不完整的部分
                    
                    for (const line of lines) {
                        if (line.startsWith('data: ')) {
                            const data = line.substring(6);
                            this.handleStreamData(data, assistantEl);
                        }
                    }
                    
                    readChunk();
                });
            };
            
            readChunk();
        });
    },
    
    handleStreamData(data, assistantEl) {
        try {
            const parsed = JSON.parse(data.replace(/\\n/g, '\n'));
            
            if (parsed.type === 'text') {
                assistantEl.querySelector('.message-content').textContent += parsed.content;
            } else if (parsed.type === 'solution') {
                Solution.show(parsed);
            } else if (parsed.type === 'done') {
                // 完成
            }
        } catch (e) {
            // 简单文本追加
            assistantEl.querySelector('.message-content').textContent += data.replace(/\\n/g, '\n');
        }
    },
    
    addMessage(role, content) {
        const containerEl = document.getElementById('messages-container');
        
        const messageEl = document.createElement('div');
        messageEl.className = 'message ' + role;
        messageEl.innerHTML = `
            <div class="message-content">${content}</div>
            <div class="message-time">${new Date().toLocaleTimeString()}</div>
        `;
        
        containerEl.appendChild(messageEl);
        containerEl.scrollTop = containerEl.scrollHeight;
        
        return messageEl;
    },
    
    async loadMessages(conversationId) {
        try {
            const response = await fetch('/api/conversation/' + conversationId + '/messages', {
                headers: {'Authorization': 'Bearer ' + App.token}
            });
            
            const messages = await response.json();
            
            const containerEl = document.getElementById('messages-container');
            containerEl.innerHTML = '';
            
            messages.forEach(msg => {
                this.addMessage(msg.role.toLowerCase(), msg.content);
            });
        } catch (error) {
            console.error('加载消息失败:', error);
        }
    }
};

// 初始化对话模块
document.addEventListener('DOMContentLoaded', () => {
    Chat.bindEvents();
});
```

- [ ] **Step 2: 提交变更**

```bash
git add src/main/resources/static/js/chat.js
git commit -m "feat: add chat JavaScript module"
```

---

## Task 5: 创建方案展示模块JS

**Files:**
- Create: `src/main/resources/static/js/solution.js`

- [ ] **Step 1: 创建solution.js**

```javascript
// 方案展示模块
const Solution = {
    currentSteps: [],
    
    show(solutionData) {
        const panelEl = document.getElementById('solution-panel');
        panelEl.style.display = 'block';
        
        this.currentSteps = solutionData.steps || [];
        this.renderSteps();
    },
    
    renderSteps() {
        const panelEl = document.getElementById('solution-panel');
        
        panelEl.innerHTML = `
            <div class="solution-header">
                <h3>解决方案</h3>
                <div>
                    <button id="select-all-low" class="btn-secondary">全选低风险</button>
                    <button id="select-all-auto" class="btn-secondary">全选可自动执行</button>
                    <button id="reset-selection" class="btn-secondary">重置选择</button>
                </div>
            </div>
            <div class="step-list"></div>
            <div class="solution-actions">
                <button id="confirm-execute" class="btn-primary btn-success">确认执行</button>
                <button id="cancel-solution" class="btn-secondary">取消</button>
            </div>
        `;
        
        const listEl = panelEl.querySelector('.step-list');
        
        this.currentSteps.forEach(step => {
            const stepEl = document.createElement('div');
            stepEl.className = 'step-item';
            stepEl.dataset.stepId = step.stepId;
            stepEl.innerHTML = `
                <input type="checkbox" class="step-checkbox" data-step-id="${step.stepId}">
                <div class="step-content">
                    <div class="step-header">${step.stepId}: ${step.action}</div>
                    <div class="step-meta">
                        <span>类型: ${step.operationType}</span>
                        <span class="step-risk-${step.riskLevel.toLowerCase()}">风险: ${step.riskLevel}</span>
                        <span>工具: ${step.toolName || '人工操作'}</span>
                    </div>
                    <div class="step-params">
                        参数: <pre>${JSON.stringify(step.params, null, 2)}</pre>
                    </div>
                    ${step.needConfirm ? '<div class="step-warning">⚠️ 需确认后执行</div>' : ''}
                    ${step.riskLevel === '高' ? '<div class="step-warning danger">⚠️ 高风险操作</div>' : ''}
                </div>
            `;
            
            listEl.appendChild(stepEl);
        });
        
        this.bindEvents();
    },
    
    bindEvents() {
        // 全选低风险
        document.getElementById('select-all-low').addEventListener('click', () => {
            document.querySelectorAll('.step-item').forEach(item => {
                const riskEl = item.querySelector('.step-meta span:nth-child(2)');
                if (riskEl.textContent.includes('低')) {
                    item.querySelector('.step-checkbox').checked = true;
                }
            });
        });
        
        // 全选可自动执行
        document.getElementById('select-all-auto').addEventListener('click', () => {
            this.currentSteps.forEach(step => {
                if (step.autoExecute) {
                    const checkbox = document.querySelector(`.step-checkbox[data-step-id="${step.stepId}"]`);
                    if (checkbox) checkbox.checked = true;
                }
            });
        });
        
        // 重置选择
        document.getElementById('reset-selection').addEventListener('click', () => {
            document.querySelectorAll('.step-checkbox').forEach(cb => cb.checked = false);
        });
        
        // 确认执行
        document.getElementById('confirm-execute').addEventListener('click', async () => {
            await this.executeSelected();
        });
        
        // 取消
        document.getElementById('cancel-solution').addEventListener('click', () => {
            document.getElementById('solution-panel').style.display = 'none';
        });
    },
    
    async executeSelected() {
        const selectedSteps = [];
        document.querySelectorAll('.step-checkbox:checked').forEach(cb => {
            selectedSteps.push(cb.dataset.stepId);
        });
        
        if (selectedSteps.length === 0) {
            alert('请至少选择一个步骤');
            return;
        }
        
        try {
            const response = await fetch('/api/execution/confirm', {
                method: 'POST',
                headers: {
                    'Content-Type': 'application/json',
                    'Authorization': 'Bearer ' + App.token
                },
                body: JSON.stringify({
                    conversationId: App.currentConversationId,
                    graphId: this.currentGraphId,
                    selectedSteps: selectedSteps
                })
            });
            
            const result = await response.json();
            
            // 显示执行进度
            this.showExecutionProgress(result);
        } catch (error) {
            alert('执行失败: ' + error.message);
        }
    },
    
    showExecutionProgress(result) {
        const panelEl = document.getElementById('solution-panel');
        
        panelEl.innerHTML = `
            <h3>执行进度</h3>
            <div class="progress-bar">
                <div class="progress-fill" style="width: ${result.successCount / this.currentSteps.length * 100}%"></div>
            </div>
            <div class="execution-stats">
                <span>成功: ${result.successCount}</span>
                <span>失败: ${result.failedCount}</span>
                <span>跳过: ${result.skippedCount}</span>
            </div>
            <div class="execution-results">
                ${Object.entries(result.results).map(([stepId, res]) => `
                    <div class="result-item ${res.error ? 'failed' : 'success'}">
                        <div>${stepId}: ${res.error ? '失败' : '成功'}</div>
                        ${res.error ? `<div class="error-msg">${res.error}</div>` : ''}
                        ${res.data ? `<pre>${JSON.stringify(res.data, null, 2)}</pre>` : ''}
                    </div>
                `).join('')}
            </div>
            <button id="close-progress" class="btn-secondary">关闭</button>
        `;
        
        document.getElementById('close-progress').addEventListener('click', () => {
            panelEl.style.display = 'none';
        });
    }
};
```

- [ ] **Step 2: 提交变更**

```bash
git add src/main/resources/static/js/solution.js
git commit -m "feat: add solution JavaScript module"
```

---

## Task 6: 配置静态资源访问

**Files:**
- Modify: `src/main/java/org/example/smartcustomer/config/SecurityConfig.java`

- [ ] **Step 1: 更新SecurityConfig允许静态资源访问**

在 `securityFilterChain` 方法的 `authorizeHttpRequests` 中添加：

```java
.requestMatchers("/css/**", "/js/**", "/index.html", "/favicon.ico").permitAll()
```

- [ ] **Step 2: 提交变更**

```bash
git add src/main/java/org/example/smartcustomer/config/SecurityConfig.java
git commit -m "feat: allow static resources access"
```

---

## Task 7: 验证前端模块

**Files:**
- None

- [ ] **Step 1: 编译项目**

Run: `mvn clean compile`
Expected: BUILD SUCCESS

- [ ] **Step 2: 启动应用并访问**

Run: `mvn spring-boot:run`
Expected: 应用启动成功

访问: `http://localhost:8080/index.html`
Expected: 页面正常显示

- [ ] **Step 3: 最终提交**

```bash
git add .
git commit -m "feat: complete Phase 8 - frontend UI"
```

---

## 验收标准

1. 登录界面正常显示
2. 登录成功后跳转主界面
3. 会话列表正确显示
4. 可创建新会话
5. 可发送消息并接收流式回复
6. 方案展示界面正确显示步骤列表
7. 可勾选步骤并确认执行
8. 执行进度正确显示

---

## 项目完成

完成本阶段后，整个项目所有模块已实现完毕。可进行集成测试和部署。