<template>
  <main class="login">
    <section class="card" aria-labelledby="login-title">
      <p class="system-name">ACM 集训队管理系统</p>
      <h1 id="login-title">登录</h1>
      <p class="status" id="login-status">认证功能待接入，登录暂未开放。</p>
      <fieldset class="fields" aria-describedby="login-status" disabled>
        <label class="field">
          用户名
          <input type="text" autocomplete="username" />
        </label>
        <label class="field">
          密码
          <input type="password" autocomplete="current-password" />
        </label>
        <button class="submit" type="button">登录</button>
      </fieldset>
    </section>
  </main>
</template>

<style scoped>
.login {
  box-sizing: border-box;
  display: grid;
  place-items: center;
  min-height: 100dvh;
  padding: 1rem;
}

.card {
  box-sizing: border-box;
  width: min(100%, 25rem);
  padding: clamp(1.25rem, 6vw, 2rem);
  border: 1px solid #d9e1ee;
  border-radius: 1rem;
  background: #fff;
}

.system-name,
.status {
  color: #455572;
}

.system-name,
#login-title {
  margin: 0;
}

.system-name {
  margin-bottom: 0.5rem;
}

.status {
  margin: 0.5rem 0 1.5rem;
}

.fields {
  display: grid;
  gap: 1rem;
  min-inline-size: 0;
  margin: 0;
  padding: 0;
  border: 0;
}

.field {
  display: grid;
  gap: 0.375rem;
}

.field input,
.submit {
  min-width: 0;
  min-height: 2.75rem;
  border: 1px solid #c7d2e3;
  border-radius: 0.5rem;
  font: inherit;
}

.field input {
  background: #f2f5fa;
}

.submit {
  color: #334564;
  background: #e0e7f2;
}
</style>
