# 饭饭 Java 后端

这是饭饭现有 Node.js 后端的 Spring Boot 兼容实现。

技术栈严格参考 kd快递项目：

- Java 21
- Spring Boot 3.5.16
- Spring MVC
- MyBatis XML Mapper
- JWT Bearer
- BCrypt
- Maven

数据库说明：

- 使用 MySQL 8.0+，默认数据库 `fanfan_java`。
- 启动时通过 `schema.sql` 创建表。
- 首次启动会把 `data/dishes.json` 和 `data/shops.json` 导入 MySQL。
- 导入完成后，菜库、店铺和菜单以 MySQL 为准。
- 校内登录用户的 Agent 主路径已经迁入后端 `/api/agent/run`。

## 本地启动

后端：

```powershell
cd D:\饭饭web-java\backend
mvn spring-boot:run
```

默认地址：

```text
http://127.0.0.1:8081
```

前端另开一个终端：

```powershell
cd D:\饭饭web-java
node 开发脚本\serve.mjs . 3000
```

打开：

```text
http://127.0.0.1:3000/
```

## 可选环境变量

```text
PORT=8081
DB_HOST=127.0.0.1
DB_PORT=3306
DB_NAME=fanfan_java
DB_USERNAME=fanfan_app
DB_PASSWORD=数据库密码
JWT_SECRET=至少32字节的随机字符串
DEEPSEEK_BASE=https://api.deepseek.com/v1
DEEPSEEK_API_KEY=服务器端 DeepSeek Key
AMAP_API_KEY=高德 Web 服务 Key
SUBMIT_ADMIN_KEY=菜单审核密钥
```

LLM 和审核密钥只从环境变量读取，不写入代码。

## MySQL 部署

```text
DB_HOST=mysql
DB_PORT=3306
DB_NAME=fanfan_java
DB_USERNAME=<username>
DB_PASSWORD=<password>
DB_DRIVER=com.mysql.cj.jdbc.Driver
DB_INIT_MODE=always
```

打包：

```powershell
mvn clean package
java -jar target\fanfan-java-backend-1.0.0.jar
```

## 已兼容接口

```text
GET  /api/health
POST /api/register
POST /api/login
GET  /api/me
GET  /api/profile
PUT  /api/profile
GET  /api/settings
PUT  /api/settings
GET  /api/submit/health
POST /api/submit
GET  /api/submit/mine
GET  /api/submit/pending
POST /api/submit/review
POST /api/agent/run
POST /api/ai/chat
POST /api/llm
POST /api/amap
```

`POST /api/agent/run` 在 Java 后端执行最多 14 步工具调用；未配置
DeepSeek Key 时自动使用 Java 本地算法兜底。

`POST /api/ai/chat` 由后端读取账号画像并组装聊天上下文。
校外 Agent 使用 `AMAP_API_KEY` 在 Java 后端完成地理编码和 POI 搜索。

`POST /api/llm` 原样透传 `messages`、`tools` 和 `tool_choice`，并返回
`text`、`reasoning`、`tool_calls`、`model`、`ms` 和 `usage`。
