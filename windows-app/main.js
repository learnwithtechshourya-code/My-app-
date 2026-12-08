const { app, BrowserWindow, Menu, session, shell } = require("electron");
const fs = require("fs");
const path = require("path");

function createMainWindow() {
  const iconPath = path.join(__dirname, "build", "icon.png");
  const windowOptions = {
    width: 1200,
    height: 820,
    minWidth: 900,
    minHeight: 620,
    title: "WinISO Hub",
    backgroundColor: "#0b1120",
    autoHideMenuBar: true,
    webPreferences: {
      contextIsolation: true,
      nodeIntegration: false,
      sandbox: true
    }
  };

  if (fs.existsSync(iconPath)) {
    windowOptions.icon = iconPath;
  }

  const mainWindow = new BrowserWindow(windowOptions);
  mainWindow.setMenuBarVisibility(false);

  mainWindow.webContents.setWindowOpenHandler(({ url }) => {
    if (url.startsWith("http://") || url.startsWith("https://") || url.startsWith("mailto:")) {
      shell.openExternal(url);
    }
    return { action: "deny" };
  });

  mainWindow.webContents.on("will-navigate", (event, url) => {
    if (url.startsWith("http://") || url.startsWith("https://") || url.startsWith("mailto:")) {
      event.preventDefault();
      shell.openExternal(url);
    }
  });

  mainWindow.loadFile(path.join(__dirname, "web", "index.html"));
}

app.whenReady().then(() => {
  Menu.setApplicationMenu(null);

  session.defaultSession.webRequest.onBeforeSendHeaders(
    { urls: ["https://formsubmit.co/*"] },
    (details, callback) => {
      details.requestHeaders.Origin = "https://winisohub.app";
      details.requestHeaders.Referer = "https://winisohub.app/";
      callback({ requestHeaders: details.requestHeaders });
    }
  );

  createMainWindow();

  app.on("activate", () => {
    if (BrowserWindow.getAllWindows().length === 0) {
      createMainWindow();
    }
  });
});

app.on("window-all-closed", () => {
  if (process.platform !== "darwin") {
    app.quit();
  }
});
