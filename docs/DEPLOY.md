# FlashTrade 免費雲端部署指南（Neon + Render）

專案的 `Dockerfile` 已經採用 **三階段構建（Node 前端編譯 → Maven 後端打包 → JRE 運行）**，只要部署單一 Docker 容器即可同時運行 React 前端與 Spring Boot 後端。

---

## 第一步：建立免費雲端資料庫（Neon PostgreSQL）
1. 打開 [https://neon.tech](https://neon.tech) 用 GitHub 登入，建立一個 Free Tier 專案（Region 選離你近的如 `Singapore`）。
2. 在 Neon Console 複製連線參數，拼出 JDBC URL：
   ```text
   jdbc:postgresql://<你的Neon主機名>/<資料庫名>?sslmode=require
   ```
3. 記下 `DB_USER` 和 `DB_PASS`。
   *(註：本系統已內建 Redis 不可用時自動降級回資料庫的機制，沒有配置 Redis 也能正常完整運行；若想加免費 Redis，可去 [https://upstash.com](https://upstash.com) 建一個並填入 `REDIS_HOST` / `REDIS_PORT` / `REDIS_PASSWORD`。)*

---

## 第二步：推送程式碼到 GitHub
在 `/home/zedran/workspace/flash-trade` 執行（把網址換成你自己的 GitHub 倉庫）：
```bash
git remote add origin https://github.com/<你的用戶名>/flash-trade.git
git push -u origin main
```

---

## 第三步：Render 一鍵部署 Docker
1. 打開 [https://render.com](https://render.com) 用 GitHub 登入 → **New + → Web Service**。
2. 選擇 `flash-trade` 倉庫，Runtime 會自動識別為 **Docker**，方案選 **Free**。
3. 在 **Environment Variables** 填入以下環境變數：
   | Key | Value 範例 |
   | --- | --- |
   | `DB_URL` | `jdbc:postgresql://ep-xxx.ap-southeast-1.aws.neon.tech/neondb?sslmode=require` |
   | `DB_USER` | `neondb_owner` |
   | `DB_PASS` | `<Neon 密碼>` |
   | `AUTH_SECRET` | `<任意 32 位以上隨機字串>` |
   | `PORT` | `8080` |
4. 點擊 **Deploy Web Service**，等待 3–5 分鐘建置完成。
5. 部署成功後，Flyway 會自動建表，`DataInitializer` 會自動寫入演示資料（買家 `alice/alice123`、管理員 `admin/admin123`、3 場演出與優惠碼），打開 Render 分配的 `https://xxx.onrender.com` 即可直接操作！
