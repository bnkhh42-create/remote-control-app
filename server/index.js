/**
 * 远程控制信令/中继服务器 (Remote Control Signaling & Relay Server)
 * ----------------------------------------------------------
 * 职责 (Responsibilities):
 *  1. 主机端 (host / 被控制的手机) 生成 6 位配对码并注册
 *  2. 控制端 (viewer / 发起控制的手机) 使用配对码连接
 *  3. 主机必须在手机上点击"允许"按钮,服务器才会建立转发通道
 *  4. 建立通道后,转发屏幕帧 (host -> viewer) 与触摸指令 (viewer -> host)
 *
 * 启动:
 *   npm install
 *   node index.js
 *
 * 环境变量:
 *   PORT (默认 8080)
 */

const http = require('http');
const WebSocket = require('ws');
const crypto = require('crypto');

const PORT = process.env.PORT || 8080;

const server = http.createServer((req, res) => {
  res.writeHead(200, { 'Content-Type': 'text/plain; charset=utf-8' });
  res.end('远程控制信令服务器正在运行\n');
});

const wss = new WebSocket.Server({ server });

// code -> { hostWs, viewerWs, hostApproved, pendingViewerInfo, hostDeviceName }
const sessions = new Map();

function genCode() {
  let code;
  do {
    code = String(crypto.randomInt(100000, 999999));
  } while (sessions.has(code));
  return code;
}

function send(ws, obj) {
  if (ws && ws.readyState === WebSocket.OPEN) {
    ws.send(JSON.stringify(obj));
  }
}

function cleanupSession(code) {
  sessions.delete(code);
}

wss.on('connection', (ws) => {
  ws.isAlive = true;
  ws.on('pong', () => (ws.isAlive = true));

  let myCode = null;
  let myRole = null; // 'host' | 'viewer'

  ws.on('message', (raw, isBinary) => {
    // 二进制消息 = 屏幕帧数据 (只会由 host 发送, 原样转发给 viewer)
    if (isBinary) {
      if (myRole === 'host' && myCode) {
        const sess = sessions.get(myCode);
        if (sess && sess.hostApproved && sess.viewerWs) {
          sess.viewerWs.send(raw, { binary: true });
        }
      }
      return;
    }

    let msg;
    try {
      msg = JSON.parse(raw.toString());
    } catch (e) {
      return;
    }

    switch (msg.type) {
      // 主机端: 请求生成配对码
      case 'host_register': {
        const code = genCode();
        myCode = code;
        myRole = 'host';
        sessions.set(code, {
          hostWs: ws,
          viewerWs: null,
          hostApproved: false,
          pendingViewerInfo: null,
          hostDeviceName: msg.deviceName || '未知设备',
        });
        send(ws, { type: 'host_registered', code });
        break;
      }

      // 控制端: 使用配对码(手动输入或扫码得到)请求连接
      case 'viewer_request': {
        const code = msg.code;
        const sess = sessions.get(code);
        if (!sess) {
          send(ws, { type: 'error', message: '配对码无效或已过期' });
          return;
        }
        if (sess.viewerWs) {
          send(ws, { type: 'error', message: '该设备已被其他控制端连接' });
          return;
        }
        myCode = code;
        myRole = 'viewer';
        sess.viewerWs = ws;
        sess.pendingViewerInfo = { deviceName: msg.deviceName || '未知设备' };

        if (sess.rememberThisViewer) {
          // 主机此前已勾选"记住此设备", 自动放行(仍会在主机端弹出一个通知提示)
          sess.hostApproved = true;
          send(sess.hostWs, { type: 'viewer_auto_connected', viewerInfo: sess.pendingViewerInfo });
          send(ws, { type: 'connected' });
        } else {
          // 必须等待主机手动点击"允许"
          send(sess.hostWs, {
            type: 'approval_request',
            viewerInfo: sess.pendingViewerInfo,
          });
          send(ws, { type: 'waiting_for_approval' });
        }
        break;
      }

      // 主机端: 用户点击了"允许"或"拒绝"
      case 'host_approval_response': {
        const sess = sessions.get(myCode);
        if (!sess) return;
        if (msg.approved) {
          sess.hostApproved = true;
          if (msg.remember) sess.rememberThisViewer = true;
          send(sess.viewerWs, { type: 'connected' });
        } else {
          send(sess.viewerWs, { type: 'error', message: '对方拒绝了本次连接请求' });
          sess.viewerWs = null;
        }
        break;
      }

      // 控制端 -> 主机: 触摸/手势指令 (JSON 透传)
      case 'touch_event': {
        const sess = sessions.get(myCode);
        if (sess && sess.hostApproved && sess.hostWs) {
          send(sess.hostWs, { type: 'touch_event', data: msg.data });
        }
        break;
      }

      // 任意一方: 主动断开本次会话
      case 'end_session': {
        const sess = sessions.get(myCode);
        if (sess) {
          send(sess.hostWs, { type: 'session_ended' });
          send(sess.viewerWs, { type: 'session_ended' });
          cleanupSession(myCode);
        }
        break;
      }

      default:
        break;
    }
  });

  ws.on('close', () => {
    if (!myCode) return;
    const sess = sessions.get(myCode);
    if (!sess) return;
    if (myRole === 'host') {
      send(sess.viewerWs, { type: 'session_ended', reason: '主机已断开' });
      cleanupSession(myCode);
    } else if (myRole === 'viewer') {
      sess.viewerWs = null;
      sess.hostApproved = false;
      send(sess.hostWs, { type: 'viewer_disconnected' });
    }
  });
});

// 心跳检测, 清理死连接
const heartbeat = setInterval(() => {
  wss.clients.forEach((ws) => {
    if (ws.isAlive === false) return ws.terminate();
    ws.isAlive = false;
    ws.ping();
  });
}, 30000);

wss.on('close', () => clearInterval(heartbeat));

server.listen(PORT, () => {
  console.log(`信令服务器已启动,监听端口 ${PORT}`);
});
