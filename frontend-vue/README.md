# 饭饭 Vue 前端

这是饭饭的新前端，使用 Vue 3、Vue Router 和 Vite。菜品、店铺、菜单、用户画像、聊天和 Agent 数据全部通过 Spring Boot 后端获取，不再加载 `data/db.js` 或 `data/shops.json`。

## 路由

| 路径 | 页面 |
| --- | --- |
| `/` | 推荐 |
| `/ai` | 饭饭 AI |
| `/discover` | 发现美食 |
| `/discover/shop/:shopId` | 档口完整菜单 |
| `/me` | 登录、口味和习惯 |
| `/memory/:section` | AI 记忆全记录 |

## 本地开发

先启动后端 `http://127.0.0.1:8081`，再运行：

```bash
npm install
npm run dev
```

访问 `http://127.0.0.1:3000/`。Vite 会把 `/api` 代理到后端。

## 生产构建

```bash
npm run build
```

产物在 `dist/`。Nginx 必须把未知路径回退到 `index.html`，否则 Vue Router 的刷新会返回 404：

```nginx
location / {
    try_files $uri $uri/ /index.html;
}
```

`/api/` 由 Nginx 代理到后端：

```nginx
location /api/ {
    proxy_pass http://fanfan-backend:8081;
}
```

## Docker

```bash
docker build -t fanfan-web:1.0 .
docker run --rm -p 8083:80 --network fanfan-net fanfan-web:1.0
```

生产环境通常由 Compose 同时启动 `fanfan-mysql`、`fanfan-backend` 和 `fanfan-web`。
