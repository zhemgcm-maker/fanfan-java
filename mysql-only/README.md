# 饭饭 MySQL 单容器部署包

这个部署包只包含：

```text
一个 MySQL 8.4 容器
一个 fanfan_java 数据库
一个数据目录
菜品、店铺和菜单初始化数据
```

不包含后端、前端或额外网络。

## Linux 部署

把整个 `mysql-only` 目录上传到：

```text
/home/student/fanfan-mysql-only
```

进入目录：

```bash
cd /home/student/fanfan-mysql-only
cp .env.example .env
nano .env
```

填写两个密码：

```env
MYSQL_ROOT_PASSWORD=十六进制随机密码
FANFAN_DB_PASSWORD=另一个十六进制随机密码
```

启动：

```bash
docker compose up -d
docker compose ps
docker compose logs -f fanfan-mysql
```

第一次启动会自动：

1. 创建 `fanfan_java` 数据库。
2. 创建 `fanfan_app` 账号。
3. 创建 `dishes`、`shops`、`shop_menu_items`。
4. 导入 2660 道菜和 75 家店。
5. 导入全部店铺菜单。

## 数据位置

宿主机数据目录：

```text
/home/student/fanfan-mysql-only/data
```

容器内数据目录：

```text
/var/lib/mysql
```

饭饭数据库文件：

```text
/home/student/fanfan-mysql-only/data/fanfan_java
```

## 连接数据库

容器内部连接：

```bash
docker exec -it fanfan-mysql \
  mysql -ufanfan_app -p fanfan_java
```

远程连接只允许 SSH 隧道：

```bash
ssh -L 3308:127.0.0.1:3308 student@Linux主机IP
```

然后本机连接：

```text
host: 127.0.0.1
port: 3308
database: fanfan_java
user: fanfan_app
password: .env 中的 FANFAN_DB_PASSWORD
```

## 检查导入

```bash
docker exec -it fanfan-mysql \
  mysql -ufanfan_app -p fanfan_java \
  -e "SELECT COUNT(*) AS dishes FROM dishes;
      SELECT COUNT(*) AS shops FROM shops;
      SELECT COUNT(*) AS menu_items FROM shop_menu_items;"
```

预期：

```text
dishes = 2660
shops = 75
menu_items > 0
```

## 备份

```bash
docker exec fanfan-mysql \
  mysqldump -uroot -p"$MYSQL_ROOT_PASSWORD" \
  --single-transaction --default-character-set=utf8mb4 fanfan_java \
  > fanfan_java_backup.sql
```

在宿主机执行时，建议先从 `.env` 导出密码，避免把真实密码写进 shell 历史。
