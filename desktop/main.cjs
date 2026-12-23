const { app, BrowserWindow, dialog } = require("electron");
app.setName("AiM");
const url = "http://127.0.0.1:18180";
app.whenReady().then(async () => {
  let ready = false;
  for (let i = 0; i < 30; i++) {
    try {
      if ((await fetch(url)).ok) {
        ready = true;
        break;
      }
    } catch {}
    await new Promise((r) => setTimeout(r, 1000));
  }
  if (!ready) {
    dialog.showErrorBox("AiM", "서버를 먼저 시작해 주세요.");
    app.quit();
    return;
  }
  const win = new BrowserWindow({
    icon: require("node:path").join(__dirname, "aim.png"),
    width: 1600,
    height: 950,
    minWidth: 1080,
    autoHideMenuBar: true,
    webPreferences: {
      sandbox: true,
      contextIsolation: true,
      nodeIntegration: false,
    },
  });
  win.webContents.setWindowOpenHandler(() => ({ action: "deny" }));
  win.webContents.on("will-navigate", (e, target) => {
    if (new URL(target).origin !== url) e.preventDefault();
  });
  await win.loadURL(url);
});
app.on("window-all-closed", () => app.quit());
