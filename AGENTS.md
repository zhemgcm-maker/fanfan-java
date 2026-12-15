# Repository Guidelines

饭饭 · 今天吃啥由 Vue 3 前端、Spring Boot 后端和 MySQL 数据库组成。

当前前端正本位于 `frontend-vue/`，使用 Vue Router 的 History 路由：

```text
/                       推荐
/ai                     饭饭 AI
/discover               发现美食
/discover/shop/:shopId  档口完整菜单
/me                     登录、口味与习惯
/memory/:section        AI 记忆
```

## Project Structure & Module Organization（项目结构）

- `frontend-vue/` — 当前前端正本。Vue 3 + Vue Router + Vite，接口统一通过 `/api`。
- `backend/` — Spring Boot 后端，负责菜品、档口、菜单、账号、用户画像、Agent、聊天和菜单提交。
- `backend/src/main/resources/data/` — 首次启动时向后端 MySQL 导入菜品和档口菜单的种子数据。
- `mysql-only/` — 独立 MySQL 部署包。
- `商家数据库/` — 人工维护的菜单原图和解析结果，不是前端运行时数据。
- 旧单文件前端及其本地数据已经从工作区移出；新前端不得重新引入 `data/db.js` 或 `data/shops.json`。

后端目录接口：

```text
GET /api/catalog/meta
GET /api/catalog
GET /api/catalog/shops/:id
GET /api/catalog/dishes
GET /api/catalog/dish-of-day
```

## Build, Test, and Development Commands

前端：

```bash
cd frontend-vue
npm install
npm run dev
npm run build
```

后端：

```bash
cd backend
mvn test
mvn package
```

改动前端后至少运行 `npm run build`。改动后端后至少运行 `mvn test`。

## Coding Style & Naming Conventions

- Vue 组件使用 SFC 和 `<script setup>`，2 空格缩进。
- 页面组件放 `src/views/`，通用组件放 `src/components/`，后端数据状态放 `src/stores/`。
- 菜品、商家、菜单和用户画像不得复制到前端常量中；统一从后端接口读取。
- 页面文案使用中文；接口错误要显示可操作的信息。

## Testing Guidelines

- 前端：`npm run build` 必须通过。
- 后端：`mvn test` 必须通过。
- 涉及目录接口时，验证 `/api/catalog` 的菜品、店铺、菜单计数和 MySQL 数据一致。
- 涉及 History 路由时，确认 Nginx 使用 `try_files $uri $uri/ /index.html`。

## Commit & Pull Request Guidelines

- 提交信息为**单行中文**，无 `feat:`/`fix:` 前缀；多个改动用 `；` 分隔，并说明修掉了什么（例：`默认改为 Agent 模式……；修掉需求里预算上限与闸门口径不一致导致 agent 空烧步数的 bug`）。
- 提交前至少跑 `check-syntax` + 受影响的 `test-*`。
- 若开 PR，请写清前后端改动范围、执行过的构建与测试，以及 UI 改动截图。

## Security & Configuration Tips

- DeepSeek、高德、数据库和审核密钥只放后端环境变量。
- Vue 前端只能通过 `/api` 调用后端，不得写入密钥。
- 菜单照片留在本机或后端提交表，不要复制到前端源码。
