# 饭饭 AI · 今天吃啥

饭饭由 Vue 3 前端、Spring Boot 后端和 MySQL 数据库组成。旧单文件前端已经移出当前工作区，菜品、档口、菜单和用户数据统一由后端提供。

## 项目结构

```text
backend/                 Spring Boot 后端
frontend-vue/            Vue 3 + Vue Router + Vite 前端
mysql-only/              独立 MySQL 部署包
deploy/mysql/            完整 Compose 使用的 MySQL 配置
商家数据库/              菜单照片、解析结果和补菜资料
开发脚本/                仍在使用中的 OCR、解析和种子生成脚本
Java后端接口文档.md      当前接口文档
标签规范.md              菜品分类、角色和标签规范
```

## 路由

```text
/                       推荐
/ai                     饭饭 AI
/discover               发现美食
/discover/shop/:shopId  档口完整菜单
/me                     登录、口味与习惯
/memory/:section        AI 记忆
```

## 本地开发

先启动后端。后端本机端口为 `8081`，数据库可以连接虚拟机里的 `fanfan-mysql`。

```bash
cd backend
mvn spring-boot:run
```

再启动前端：

```bash
cd frontend-vue
npm install
npm run dev
```

访问：

```text
http://localhost:3000
```

Vite 会把 `/api` 代理到 `http://127.0.0.1:8081`。

## 数据库

当前后端使用 MySQL，数据库名：

```text
fanfan_java
```

虚拟机里的 MySQL 只监听服务器本机端口 `3308`。从自己的电脑连接时使用 SSH：

```bash
ssh -N -L 3308:127.0.0.1:3308 student@192.168.136.130
```

Spring Boot 本地运行所需变量：

```text
PORT=8081
DB_HOST=127.0.0.1
DB_PORT=3308
DB_NAME=fanfan_java
DB_USERNAME=fanfan_app
DB_PASSWORD=<FANFAN_DB_PASSWORD>
JWT_SECRET=<至少32字节随机值>
```

## 构建

前端：

```bash
cd frontend-vue
npm run build
```

产物位于 `frontend-vue/dist/`。

后端：

```bash
cd backend
mvn test
mvn package
```

产物位于 `backend/target/fanfan-java-backend-1.0.0.jar`。

## Docker

根目录的 `docker-compose.yml` 包含三个服务：

```text
fanfan-mysql
fanfan-backend
fanfan-web
```

启动：

```bash
docker compose up -d --build
```

Vue Router 使用 History 路由，Nginx 已配置：

```nginx
location / {
    try_files $uri $uri/ /index.html;
}
```

否则刷新 `/discover`、`/me` 等页面会返回 404。
