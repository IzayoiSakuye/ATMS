# ATMS

ATMS（ACM Team Management System）是面向 ACM 集训队的 Java 课程设计项目。当前版本提供 Spring Boot 后端、MySQL 用户表与初始超级管理员，以及 Vue 前端的登录入口。

## 用 Docker 构建并启动后端

准备正在运行的 Docker 和 `docker compose` 命令。首次启动时，在仓库根目录复制配置模板。已有 `.env` 时直接检查其中的配置。

```bash
cp .env.example .env
```

编辑 `.env`，分别为 `MYSQL_ROOT_PASSWORD` 和 `MYSQL_PASSWORD` 设置随机密码，并填写初始超级管理员的用户名、密码和入学年份。还必须设置 `ATMS_JWT_SECRET_BASE64`：它是至少 32 字节随机数据的 Base64 编码，与 `.env.example` 中的要求一致。可在本地运行以下命令生成，再将结果填入 `.env` 的对应字段；不要提交真实密钥。

```bash
openssl rand -base64 32
```

其他字段名称与取值要求见 [环境配置](AGENTS.md#111-本地-env-配置)。完成配置后，先校验再启动：

```bash
docker compose config -q
docker compose up -d --build --wait
docker compose ps
curl --fail http://127.0.0.1:8080/actuator/health
```

首次从空库启动时，应用会自动建表并创建初始超级管理员。健康检查返回 `{"status":"UP"}` 时，应用和数据库连接已就绪。用 `docker compose down` 停止服务，数据库卷会保留。

## 用 Docker 构建前端

在仓库根目录的 Bash 或 Zsh 中运行以下命令。生成的静态文件在 `frontend/dist/`。

若本机已有对应版本的 Node.js，可以直接执行以下命令：
```bash
cd frontend
npm ci
npm run dev
```

否则可以通过 Docker 下载容器启动

```bash
docker run --rm --user "$(id -u):$(id -g)" \
  --mount "type=bind,source=$PWD/frontend,target=/app" --workdir /app \
  node:24.23.0-bookworm-slim \
  sh -ec 'npm ci --cache /tmp/npm-cache && npm run typecheck && npm run build'
```

开发服务器和代理配置见 [前端运行说明](frontend/README.md)。数据库连接、日志和迁移核对命令见 [Docker 与交付规范](AGENTS.md#11-docker-与交付规范)。
