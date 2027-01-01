'use strict';
const { contextBridge, ipcRenderer } = require('electron');

const call = (name) => (...args) => ipcRenderer.invoke(name, ...args);
const on = (name) => (fn) => ipcRenderer.on(name, (_e, data) => fn(data));

contextBridge.exposeInMainWorld('yakala', {
  init: call('init'), parse: call('parse'), paste: call('paste'), preview: call('preview'),
  download: call('download'), cancel: call('cancel'), remove: call('remove'), copyError: call('copy-error'), open: call('open'),
  openDir: call('open-dir'), pickDir: call('pick-dir'), quality: call('quality'), theme: call('theme'),
  login: call('login'), logout: call('logout'), updateEngine: call('update-engine'), engineVersion: call('engine-version'),
  ready: () => ipcRenderer.send('ready'),
  onAsk: on('ask'), onItem: on('item'), onRemoved: on('removed'), onEngine: on('engine'),
});
