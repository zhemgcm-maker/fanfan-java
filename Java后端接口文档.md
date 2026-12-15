# 饭饭AI Java 后端接口文档

版本：1.0  
实现：Spring Boot 3.5.16 + Spring MVC + MyBatis + JWT  
最后核对：2026-12-05

## 1. 服务概览

当前项目是饭饭原 Node.js 后端的 Spring Boot 兼容版本，保留原前端调用方式和接口字段。

| 项目 | 实现 |
| --- | --- |
| Java | 21 |
| 构建工具 | Maven |
| Web 框架 | Spring Boot 3.5.16、Spring MVC |
| 数据访问 | MyBatis XML Mapper |
| 数据库 | MySQL 8.0+ |
| 连接池 | HikariCP |
| 密码存储 | BCrypt |
| 用户认证 | JWT Bearer Token |
| 大模型 | DeepSeek OpenAI 兼容接口 |
| 地图服务 | 高德地图 Web 服务 API |

本地地址：

```text
后端：http://127.0.0.1:8081
前端：http://127.0.0.1:3000
```

## 2. 启动方式

后端：

```powershell
cd D:\饭饭web-java\backend
mvn spring-boot:run
```

前端：

```powershell
cd D:\饭饭web-java
node 开发脚本\serve.mjs . 3000
```

默认数据库：

```text
fanfan_java
```

## 3. 环境变量

| 变量 | 默认值 | 作用 |
| --- | --- | --- |
| `PORT` | `8081` | 后端监听端口 |
| `DB_HOST` | `127.0.0.1` | MySQL 地址 |
| `DB_PORT` | `3306` | MySQL 端口 |
| `DB_NAME` | `fanfan_java` | 数据库名 |
| `DB_USERNAME` | `fanfan_app` | 数据库用户名 |
| `DB_PASSWORD` | 空 | 数据库密码 |
| `DB_DRIVER` | `com.mysql.cj.jdbc.Driver` | JDBC 驱动 |
| `DB_INIT_MODE` | `always` | 是否执行 `schema.sql` |
| `DB_POOL_SIZE` | `4` | 连接池最大连接数 |
| `JWT_SECRET` | 本地开发值 | JWT 签名密钥，正式环境必须更换 |
| `JWT_EXPIRE_SECONDS` | `604800` | Token 有效期，默认 7 天 |
| `DEEPSEEK_BASE` | DeepSeek 官方地址 | 大模型基础地址 |
| `DEEPSEEK_API_KEY` | 空 | 服务器端 DeepSeek Key |
| `AMAP_API_KEY` | 空 | 高德 Web 服务 Key |
| `SUBMIT_DAILY_MAX` | `5` | 每用户每天最多提交菜单数 |
| `SUBMIT_PER_MINUTE` | `2` | 每分钟最多提交次数 |
| `SUBMIT_MAX_IMAGES` | `5` | 单次最多图片数 |
| `SUBMIT_MAX_IMAGE_CHARS` | `1500000` | 单张图片 base64 最大字符数 |
| `SUBMIT_ADMIN_KEY` | 空 | 菜单审核接口密钥 |

DeepSeek Key、高德 Key、数据库密码和审核密钥不得写入前端。

## 4. 通用约定

### 4.1 请求格式

JSON 请求使用：

```http
Content-Type: application/json
```

### 4.2 用户鉴权

需要登录的接口必须携带：

```http
Authorization: Bearer <JWT>
```

JWT 中包含：

| Claim | 含义 |
| --- | --- |
| `sub` | 用户名 |
| `id` | 用户 ID |
| `username` | 用户名 |
| `iat` | 签发时间 |
| `exp` | 过期时间 |

JWT 默认有效期：

```text
604800 秒，即 7 天
```

### 4.3 公开接口

以下接口不要求 JWT：

```text
GET  /api/health
POST /api/register
POST /api/login
POST /api/amap
GET  /api/submit/health
GET  /api/submit/pending
POST /api/submit/review
```

`/api/submit/pending` 和 `/api/submit/review` 仍必须提供管理员密钥。

### 4.4 错误格式

接口错误统一返回：

```json
{
  "error": "错误说明"
}
```

未登录：

```http
HTTP/1.1 401 Unauthorized
```

```json
{
  "error": "未登录"
}
```

JWT 无效或过期：

```json
{
  "error": "登录已过期，请重新登录"
}
```

### 4.5 CORS

允许跨域来源：

```text
*
```

允许方法：

```text
GET, POST, PUT, DELETE, OPTIONS
```

允许请求头：

```text
Content-Type, Authorization
```

正式上线时应把允许来源收紧到饭饭前端域名。

## 5. 接口总览

| 方法 | 路径 | 鉴权 | 作用 |
| --- | --- | --- | --- |
| GET | `/api/health` | 无 | 后端健康检查 |
| GET | `/api/catalog/meta` | 无 | 推荐页使用的档位、学校、城市和口味元数据 |
| GET | `/api/catalog` | 无 | 后端数据库中的全部档口与菜单 |
| GET | `/api/catalog/shops/:id` | 无 | 单个档口与完整菜单 |
| GET | `/api/catalog/dishes` | 无 | 全部菜品，供记忆页查菜名 |
| GET | `/api/catalog/dish-of-day` | 无 | AI 页的今日一菜 |
| POST | `/api/register` | 无 | 注册账号 |
| POST | `/api/login` | 无 | 登录 |
| GET | `/api/me` | JWT | 当前登录用户 |
| GET | `/api/profile` | JWT | 获取口味画像 |
| PUT | `/api/profile` | JWT | 保存口味画像 |
| GET | `/api/settings` | JWT | 获取用户设置 |
| PUT | `/api/settings` | JWT | 保存用户设置 |
| GET | `/api/submit/health` | 无 | 菜单提交模块检查 |
| POST | `/api/submit` | JWT | 提交菜单图片和店名 |
| GET | `/api/submit/mine` | JWT | 查询自己的提交记录 |
| GET | `/api/submit/pending` | 管理员密钥 | 查看或导出待审核菜单 |
| POST | `/api/submit/review` | 管理员密钥 | 标记审核结果 |
| POST | `/api/agent/run` | JWT | 后端 Agent 推荐 |
| POST | `/api/ai/chat` | JWT | 后端 AI 饮食聊天 |
| POST | `/api/llm` | JWT | DeepSeek 代理 |
| POST | `/api/amap` | 无 | 高德 API 代理 |

### 5.1 前端按键与触发位置

当前前端位于：

```text
D:\饭饭web-java\frontend-vue
```

| 接口 | 前端页面 | 对应按键或触发方式 | 说明 |
| --- | --- | --- | --- |
| `GET /api/catalog/meta` | 推荐、我的 | 页面启动时读取预算、学校、城市、忌口和口味选项 | 公开只读 |
| `GET /api/catalog` | 发现美食 | 页面启动时读取全部档口与菜单 | 公开只读 |
| `GET /api/catalog/shops/:id` | 档口详情 | 刷新 `/discover/shop/:shopId` | 公开只读 |
| `GET /api/catalog/dishes` | AI 记忆 | 把菜品 ID 显示为菜名 | 公开只读 |
| `GET /api/catalog/dish-of-day` | 饭饭 AI | 今日一菜 | 公开只读 |
| `POST /api/register` | 我的 | **注册** | 成功后保存 JWT |
| `POST /api/login` | 我的 | **登录** | 成功后保存 JWT |
| `GET /api/me` | 所有页面 | 刷新页面时恢复登录态 | JWT |
| `GET/PUT /api/profile` | 我的 | 读取或保存忌口、口味和 AI 记忆 | JWT |
| `GET/PUT /api/settings` | 我的 | 读取或保存默认城市、学校和预算档位 | JWT |
| `POST /api/submit` | 发现美食 | **拍照上传菜单** → **提交给开发者审核** | JWT |
| `GET /api/submit/mine` | 我的 | 查看自己的菜单提交状态 | JWT |
| `GET /api/submit/pending` | 管理员 | 审核接口，不对普通用户展示 | 管理员密钥 |
| `POST /api/submit/review` | 管理员 | 标记审核结果 | 管理员密钥 |
| `POST /api/agent/run` | 推荐、饭饭 AI | **让饭饭配一桌**、**根据聊天推荐菜** | JWT |
| `POST /api/ai/chat` | 饭饭 AI | **发送** | JWT |
| `POST /api/llm` | 后端内部 | DeepSeek 代理 | JWT |
| `POST /api/amap` | 推荐 | 地址解析与周边店铺检索 | 公开 |

## 6. 基础接口

### 6.1 健康检查

```http
GET /api/health
```

响应：

```json
{
  "ok": true,
  "name": "今天吃啥·后端",
  "db": "mysql",
  "time": 1790000000000
}
```

`db` 可能为：

- `mysql`

## 7. 账号接口

### 7.1 注册

```http
POST /api/register
```

请求：

```json
{
  "username": "fanfan",
  "password": "Pass1234"
}
```

约束：

- 用户名 2 至 20 个字符。
- 密码至少 4 位。
- 用户名不能重复。

成功响应：

```json
{
  "token": "<JWT>",
  "user": {
    "id": "<UUID>",
    "username": "fanfan"
  }
}
```

错误：

| 状态码 | 情况 |
| --- | --- |
| `400` | 用户名或密码不合法 |
| `409` | 用户名已被注册 |

### 7.2 登录

```http
POST /api/login
```

请求：

```json
{
  "username": "fanfan",
  "password": "Pass1234"
}
```

成功响应与注册接口一致。

登录失败：

```http
HTTP/1.1 401 Unauthorized
```

```json
{
  "error": "用户名或密码错误"
}
```

### 7.3 当前用户

```http
GET /api/me
Authorization: Bearer <JWT>
```

响应：

```json
{
  "id": "<UUID>",
  "username": "fanfan"
}
```

## 8. 跨设备数据同步

### 8.1 获取口味画像

```http
GET /api/profile
Authorization: Bearer <JWT>
```

有数据时：

```json
{
  "profile": {
    "allergies": ["花生"],
    "tastes": ["牛肉"],
    "ratings": {},
    "history": [],
    "memory": []
  }
}
```

尚未保存时：

```json
{
  "profile": null
}
```

### 8.2 保存口味画像

```http
PUT /api/profile
Authorization: Bearer <JWT>
```

请求：

```json
{
  "profile": {
    "allergies": ["花生"],
    "tastes": ["牛肉"],
    "ratings": {},
    "history": [],
    "memory": []
  }
}
```

响应：

```json
{
  "ok": true
}
```

实现方式：

1. 先更新当前用户记录。
2. 如果不存在，再插入。
3. 并发产生唯一键冲突时，重新执行更新。

### 8.3 获取用户设置

```http
GET /api/settings
Authorization: Bearer <JWT>
```

响应：

```json
{
  "settings": {
    "agent": "agent",
    "model": "deepseek-chat",
    "city": "baoding"
  }
}
```

尚未保存时：

```json
{
  "settings": null
}
```

### 8.4 保存用户设置

```http
PUT /api/settings
Authorization: Bearer <JWT>
```

请求：

```json
{
  "settings": {
    "agent": "agent",
    "model": "deepseek-chat",
    "city": "baoding"
  }
}
```

响应：

```json
{
  "ok": true
}
```

## 9. 菜单提交接口

### 9.1 菜单模块健康检查

```http
GET /api/submit/health
```

响应：

```json
{
  "ok": true,
  "db": "mysql",
  "dailyMax": 5,
  "perMinute": 2,
  "maxImages": 5,
  "time": 1790000000000
}
```

### 9.2 提交菜单

```http
POST /api/submit
Authorization: Bearer <JWT>
```

请求：

```json
{
  "id": "s1a2b3c4d5",
  "shop": "第三食堂 · 麻辣香锅",
  "where": "华北电力大学（保定）第三食堂二层",
  "note": "价格以现场为准",
  "at": 1790000000000,
  "images": [
    {
      "name": "menu.jpg",
      "type": "image/jpeg",
      "w": 1600,
      "h": 1067,
      "bytes": 238531,
      "data": "<base64>"
    }
  ]
}
```

服务端校验：

- 必须登录。
- 店名不能为空，最长 60 个字符。
- 图片数量不能超过 `SUBMIT_MAX_IMAGES`。
- 每张图片必须包含 `data`。
- 单张图片字符数不能超过 `SUBMIT_MAX_IMAGE_CHARS`。
- 每分钟提交次数受 `SUBMIT_PER_MINUTE` 限制。
- 每用户每天最多提交 `SUBMIT_DAILY_MAX` 家。
- 每日额度按北京时间计算。
- `id` 是幂等键，重复提交不会新增记录。

成功响应：

```json
{
  "ok": true,
  "id": "s1a2b3c4d5",
  "today": 1,
  "left": 4
}
```

错误：

| 状态码 | 情况 |
| --- | --- |
| `400` | 店名或图片参数不合法 |
| `401` | 未登录或 JWT 无效 |
| `413` | 单张图片过大 |
| `429` | 每分钟提交过快或当天额度用完 |
| `500` | 数据写入失败 |

注意：每分钟限速保存在当前 Java 实例内存中，多实例部署时不是全局限流。每日额度通过数据库计数，可跨实例生效。

### 9.3 查询自己的提交

```http
GET /api/submit/mine
Authorization: Bearer <JWT>
```

响应：

```json
{
  "items": [
    {
      "id": "s1a2b3c4d5",
      "shop_name": "第三食堂 · 麻辣香锅",
      "status": "pending",
      "review_note": null,
      "created_at": 1790000000000
    }
  ],
  "today": 1,
  "left": 4
}
```

### 9.4 查看待审核菜单

```http
GET /api/submit/pending?key=<SUBMIT_ADMIN_KEY>&list=1
```

参数：

| 参数 | 默认值 | 说明 |
| --- | --- | --- |
| `key` | 无 | 管理员审核密钥 |
| `list` | 空 | 传 `1` 时只返回摘要 |
| `limit` | `10` | 返回数量，范围 1 至 50 |

摘要响应：

```json
{
  "count": 1,
  "items": [
    {
      "id": "s1a2b3c4d5",
      "shop": "第三食堂 · 麻辣香锅",
      "where": "第三食堂二层",
      "note": "价格以现场为准",
      "images": 1,
      "at": 1790000000000
    }
  ]
}
```

管理员密钥错误返回 `404`；未配置 `SUBMIT_ADMIN_KEY` 返回 `503`。

### 9.5 导出待审核菜单

```http
GET /api/submit/pending?key=<SUBMIT_ADMIN_KEY>
```

不传 `list=1` 时返回带图片的 JSON 附件：

```json
{
  "v": 1,
  "exportedAt": "2026-12-05T08:00:00Z",
  "count": 1,
  "truncated": false,
  "submissions": [
    {
      "id": "s1a2b3c4d5",
      "at": 1790000000000,
      "shop": "第三食堂 · 麻辣香锅",
      "where": "第三食堂二层",
      "note": "价格以现场为准",
      "images": []
    }
  ]
}
```

响应头包含：

```http
Content-Type: application/json
Content-Disposition: attachment; filename*=UTF-8''fanfan-pending-YYYY-MM-DD.json
```

单次导出上限约 6 MB；超过上限时 `truncated` 为 `true`。

### 9.6 标记审核结果

```http
POST /api/submit/review
```

请求：

```json
{
  "key": "<SUBMIT_ADMIN_KEY>",
  "ids": ["s1a2b3c4d5"],
  "status": "accepted",
  "note": "菜单已核验并入库"
}
```

`status` 只允许：

- `accepted`
- `rejected`

响应：

```json
{
  "ok": true,
  "updated": 1,
  "status": "accepted"
}
```

## 10. DeepSeek 大模型代理

```http
POST /api/llm
Authorization: Bearer <JWT>
```

该接口只代理模型请求，不执行前端 Agent 工具。饭饭的 Agent 主循环和工具执行仍在浏览器中。

请求：

```json
{
  "model": "deepseek-chat",
  "temperature": 0.3,
  "max_tokens": 2048,
  "messages": [
    {
      "role": "user",
      "content": "推荐一桌川菜"
    }
  ],
  "tools": [
    {
      "type": "function",
      "function": {
        "name": "search_dishes",
        "description": "检索菜品",
        "parameters": {
          "type": "object",
          "properties": {
            "query": {
              "type": "string"
            }
          },
          "required": ["query"]
        }
      }
    }
  ],
  "tool_choice": "auto"
}
```

默认参数：

| 参数 | 默认值 |
| --- | --- |
| `model` | `deepseek-chat` |
| `temperature` | `0.7` |
| `max_tokens` | `4096` |
| `tool_choice` | `auto` |

成功响应：

```json
{
  "text": "",
  "reasoning": "",
  "tool_calls": [
    {
      "id": "call_xxx",
      "type": "function",
      "function": {
        "name": "search_dishes",
        "arguments": "{\"query\":\"川菜\"}"
      }
    }
  ],
  "model": "deepseek-chat",
  "ms": 1530,
  "usage": {
    "prompt": 120,
    "completion": 45
  }
}
```

说明：

- `messages` 必须是数组。
- `tools` 非空时原样透传。
- `tool_calls` 原样返回给前端。
- 前端执行工具后，再携带新的 `messages` 请求本接口。
- 未配置 `DEEPSEEK_API_KEY` 返回 `500`。
- DeepSeek 返回 401、402、429 等错误时，本接口统一返回 `502`。

## 11. 高德地图代理

```http
POST /api/amap
```

该接口不要求 JWT。

请求：

```json
{
  "path": "/geocode/geo",
  "params": {
    "address": "华北电力大学保定二校区"
  }
}
```

`path` 只允许：

```text
字母、数字、斜杠、下划线、短横线
```

成功响应为高德原始 JSON：

```json
{
  "status": "1",
  "info": "OK",
  "infocode": "10000",
  "count": "1",
  "geocodes": [
    {
      "formatted_address": "河北省保定市...",
      "location": "115.000000,38.000000"
    }
  ]
}
```

错误：

| 状态码 | 情况 |
| --- | --- |
| `400` | `path` 不合法 |
| `500` | 未配置 `AMAP_API_KEY` |
| `502` | 高德连接失败、HTTP 错误或 JSON 无法解析 |

正式部署时应限制该接口的调用来源和频率，避免高德免费额度被滥用。

## 12. 数据库结构

### 12.1 `users`

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `id` | `VARCHAR(64)` | 主键，UUID |
| `username` | `VARCHAR(20)` | 唯一用户名 |
| `password_hash` | `VARCHAR(100)` | BCrypt 哈希 |
| `created_at` | `BIGINT` | 毫秒时间戳 |

### 12.2 `profiles`

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `user_id` | `VARCHAR(64)` | 主键 |
| `data` | `TEXT` | 用户画像 JSON |

### 12.3 `settings`

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `user_id` | `VARCHAR(64)` | 主键 |
| `data` | `TEXT` | 用户设置 JSON |

### 12.4 `menu_submissions`

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `id` | `VARCHAR(40)` | 主键，幂等 ID |
| `user_id` | `VARCHAR(64)` | 提交用户 |
| `shop_name` | `VARCHAR(60)` | 店名 |
| `where_text` | `VARCHAR(120)` | 位置说明 |
| `note` | `VARCHAR(300)` | 用户备注 |
| `images` | `TEXT` | base64 图片 JSON |
| `status` | `VARCHAR(20)` | `pending`、`accepted`、`rejected` |
| `review_note` | `VARCHAR(200)` | 审核备注 |
| `created_at` | `BIGINT` | 提交时间 |
| `reviewed_at` | `BIGINT` | 审核时间 |
| `reviewed_by` | `VARCHAR(64)` | 审核人 |

## 13. 标准状态码

| 状态码 | 含义 |
| --- | --- |
| `200` | 成功 |
| `400` | 参数或 JSON 格式错误 |
| `401` | 未登录、JWT 无效或账号密码错误 |
| `404` | 管理员密钥错误 |
| `409` | 用户名冲突 |
| `413` | 图片过大 |
| `429` | 提交过快或超过每日额度 |
| `500` | 服务端配置或数据库错误 |
| `502` | DeepSeek 或高德上游服务失败 |
| `503` | 审核密钥未配置 |

## 14. 当前兼容说明

- 前端仍使用原饭饭页面和原 JSON 字段，只切换 `API_BASE`。
- 登录后的 Agent 模式已经优先调用后端 `/api/agent/run`。
- Java 后端负责菜品检索、忌口过滤、排名、店铺菜单查询、配桌和 finalize 校验。
- 校外模式通过 Java 高德工具完成地址解析和 POI 搜索。
- 饭饭AI聊天和“根据聊天推荐菜”已经切换到后端。
- 前端旧 Agent 循环、工具执行器和工具定义已删除；前端只保留界面、后端调用与算法模式。
- 后端未配置 DeepSeek 时，`/api/agent/run` 会执行 Java 本地算法兜底。
- 本地未配置高德后端 Key 时，前端会尝试使用设备端已有配置。
- `/api/amap` 当前公开，上线前应增加来源或频率限制。
- MySQL 部署时设置：

```text
DB_HOST=mysql
DB_PORT=3306
DB_NAME=fanfan_java
DB_DRIVER=com.mysql.cj.jdbc.Driver
DB_USERNAME=<username>
DB_PASSWORD=<password>
DB_INIT_MODE=always
```

## 15. 后端 Agent 推荐

```http
POST /api/agent/run
Authorization: Bearer <JWT>
Content-Type: application/json
```

前端按键：

```text
推荐页 → 开始推荐 #goBtn
```

当前切换条件：

- 用户已经登录。
- 设置中的决策模式为 Agent。
- 当前不是离线状态。

请求：

```json
{
  "city": "baoding",
  "place": "campus",
  "school": "ncepu-bd",
  "address": "华北电力大学二校区",
  "category": "rice",
  "cravingText": "",
  "budgetPerPerson": 60,
  "people": 1,
  "spiceMax": 3,
  "cravingTags": ["家常菜"],
  "avoidDishIds": [],
  "avoidShopIds": []
}
```

成功响应：

```json
{
  "ok": true,
  "source": "agent",
  "restaurant": {
    "id": "local-xxx",
    "name": "食堂档口",
    "place": "campus",
    "campus": "华北电力大学（保定）",
    "canteen": "第三食堂",
    "avg": 15
  },
  "items": [
    {
      "dishId": "cp0001",
      "name": "招牌饭",
      "role": "main",
      "price": 16,
      "qty": 1,
      "desc": "菜品说明"
    }
  ],
  "total": 28,
  "perPerson": 28,
  "reason": "根据预算、口味和店铺菜单完成推荐",
  "anchorDishId": "cp0001",
  "ranking": [
    {
      "rank": 1,
      "score": 78.5,
      "selected": true,
      "restaurant": {
        "id": "local-xxx",
        "name": "食堂档口"
      },
      "items": [],
      "total": 28,
      "perPerson": 28,
      "reason": "主菜契合今日想吃；整桌预算落在目标区间",
      "breakdown": [
        { "label": "主菜契合", "score": 24, "max": 30 },
        { "label": "预算契合", "score": 28, "max": 30 },
        { "label": "搭配完整", "score": 14, "max": 20 },
        { "label": "店铺靠谱", "score": 12.5, "max": 20 }
      ]
    }
  ],
  "trace": [
    {
      "step": 1,
      "tool": "search_dishes",
      "summary": "返回 20 条结果"
    }
  ]
}
```

`source` 可能为：

- `agent`：DeepSeek 完成工具调用。
- `algorithm`：未配置模型或模型失败时，由 Java 本地算法兜底。

`ranking` 为按 100 分制综合评分排序的候选饭桌，同一家店只保留最高分的一桌；`selected=true` 是当前主推方案。评分由主菜契合 30、预算契合 30、搭配完整 20、店铺靠谱 20 组成。

后端已实现的 12 个工具：

```text
search_dishes
get_dish
filter_dishes
rank_dishes
get_profile
remember
search_shops
get_nearby
get_shop_menu
list_shops_for_dish
build_combo
finalize
```

安全规则：

- 店铺和菜品 ID 必须出现在本轮工具结果中。
- 忌口和辣度是硬过滤。
- 整桌总价不能超过“人均预算 × 人数”。
- Agent 最多执行 14 步。
- 模型调用失败时不会把工具执行重新交给前端。

校外模式额外要求：

- 配置 `AMAP_API_KEY`。
- Java 后端调用高德地理编码和周边 POI 搜索。
- 高德店铺会结合本地菜系候选生成可配桌结果。
- 未配置高德 Key 时返回明确错误，不再偷偷调用浏览器搜店。

## 16. 后端 AI 饮食聊天

```http
POST /api/ai/chat
Authorization: Bearer <JWT>
Content-Type: application/json
```

前端按键：

```text
饭饭AI → 发送 #aiSendBtn
```

请求：

```json
{
  "messages": [
    {
      "role": "user",
      "content": "川菜有什么特点？"
    }
  ]
}
```

服务端行为：

1. 从 JWT 获取当前用户。
2. 从数据库读取忌口和口味画像。
3. 添加饭饭专用 System Prompt。
4. 只保留最近 12 条有效聊天消息。
5. 调用 DeepSeek。
6. 返回纯文本回复。

成功响应：

```json
{
  "text": "川菜讲究麻辣鲜香……",
  "model": "deepseek-chat",
  "ms": 1830,
  "usage": {
    "prompt": 220,
    "completion": 98
  }
}
```

未配置 `DEEPSEEK_API_KEY` 时返回 `500`，由前端显示连接失败提示。

