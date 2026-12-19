"""The local draw dialog. It shares the gallery's image cache and full-screen preview."""
from __future__ import annotations

import queue
import sqlite3
import threading
import tkinter as tk

from PIL import Image, ImageOps, ImageTk

from downloader import Cancelled, DownloadError, get_detail, get_preview_bytes
from draw_archive import DrawArchive
from draw_pool import DrawPool, NAMES
from draw_sound import Cue, DrawSound
from draw_stage import DrawStage, INK, LILAC, PALETTES
from gallery_motion import motion_enabled
from gallery_ui import (RoundedButton, decode_preview_image, fit_text, label, measure_font,
                        px, round_corners, set_title_bar_colors, ui_font, use_dark_title_bar)


PANEL = "#1b1833"
BASE = "#141129"
MUTED = "#b6b1d6"


def _fetch(jobs, results, cancelled):
    """Fetch only public pack metadata or artwork, with no Tk objects in worker threads."""
    while not cancelled.is_set():
        job = jobs.get()
        if job is None:
            return
        kind, key, data, stop = job
        if stop.is_set():
            continue
        try:
            if kind == "pool":
                results.put((kind, key, None, get_detail(data, stop), None))
            else:
                for url in data:
                    try:
                        content = get_preview_bytes(url, stop)
                    except (DownloadError, OSError):
                        continue
                    results.put((kind, key, url, content, None))
                    break
                else:
                    results.put((kind, key, None, None, "图片不可用"))
        except Cancelled:
            continue
        except (DownloadError, ValueError, OSError, TypeError, KeyError, AttributeError) as exc:
            results.put((kind, key, None, None, str(exc)))


class DrawWindow(tk.Toplevel):
    def __init__(self, app, pack, section="draw"):
        super().__init__(app.root)
        self.withdraw()
        self.app = app
        self.pack_info = pack
        self.key = (pack.source.name, pack.id)
        self.pool = app.draw_pools.get(self.key)
        self.target = section
        self.section = "draw"
        self.sound = DrawSound()
        self.saved = app.view == "saved"
        self.changed = False
        self.phase = "loading"
        self.hits = ()
        self.cursor = 0
        self.round_no = 0
        self.cover = None
        self.error = None
        self.pending = set()
        self.poll = self.wait_job = None
        self.jobs = queue.Queue()
        self.messages = queue.SimpleQueue()
        self.cancelled = threading.Event()
        self.round_cancel = threading.Event()
        self.workers = 3
        self.title("星光抽卡 · " + pack.title)
        self.configure(bg=BASE)
        self.transient(app.root)
        sw, sh = self.winfo_screenwidth(), self.winfo_screenheight()
        width, height = min(px(1080), sw - px(36)), min(px(734), sh - px(95))
        x = max(0, min(sw-width, app.root.winfo_rootx() + (app.root.winfo_width()-width)//2))
        y = max(0, min(sh-height-px(76), app.root.winfo_rooty() + (app.root.winfo_height()-height)//2))
        self.geometry(f"{width}x{height}+{x}+{y}")
        self.minsize(min(width, px(780)), min(height, px(495)))
        self.protocol("WM_DELETE_WINDOW", self.close)
        self.bind("<Escape>", lambda _: self.escape())
        self._build()
        self.deiconify()
        use_dark_title_bar(self)
        set_title_bar_colors(self, BASE, INK)
        self.grab_set()
        self.focus_set()
        for _ in range(self.workers):
            threading.Thread(target=_fetch, args=(self.jobs, self.messages, self.cancelled),
                             daemon=True).start()
        self._image("cover", None, (pack.preview_uri,))
        if self.pool is not None:
            self._ready()
        elif self.saved:
            self._stored_pool()
        else:
            state = app.detail_states.get(pack.id)
            if state and state.complete and state.header and state.header.collection.source == pack.source:
                self._build_pool(state.items.values())
            else:
                self._load()
        self._poll()

    def _build(self):
        top = tk.Frame(self, bg=BASE)
        top.pack(side="top", fill="x", padx=px(22), pady=px(14))
        self.tabs = {}
        for key, title, icon in (("draw", "星光抽卡", "spark"), ("album", "抽卡图鉴", "grid"),
                                 ("history", "抽卡记录", "list")):
            btn = RoundedButton(top, title, lambda k=key: self.select(k), icon=icon,
                                variant="gold" if key == "draw" else "night", small=True)
            btn.pack(side="left", padx=(0, px(7)))
            self.tabs[key] = btn
            if key != "draw":
                btn.configure(state="disabled")
        RoundedButton(top, "关闭  ×", self.close, variant="night", small=True).pack(side="right")
        self.audio = RoundedButton(top, "", self._toggle_sound, variant="night", small=True)
        self.audio.pack(side="right", padx=px(8))
        self._sound_label()
        title = label(top, "", 10, fg=LILAC, width=1)
        title.pack(fill="x", expand=True, padx=px(8))
        title.bind("<Configure>", lambda e: title.configure(
            text=fit_text(self.pack_info.title, measure_font(10), e.width)))

        self.footer = bottom = tk.Frame(self, bg=BASE)
        self.actions = tk.Frame(bottom, bg=BASE)
        self.actions.pack(side="right")
        self.stats = label(bottom, "正在准备完整卡池…", 11, True, fg=INK)
        self.stats.pack(anchor="w")
        label(bottom, "本机保存进度 · 非官方概率 · 不会获得账号卡片", 9,
              fg=MUTED).pack(anchor="w", pady=(px(3), 0))
        self.panel = tk.Canvas(self, width=px(252), bg=PANEL, bd=0, highlightthickness=0)
        self.panel.bind("<Configure>", self._odds)
        self.scene = DrawStage(self, self.preview, self._settled)
        self.archive = DrawArchive(self)
        self._show_draw()

    def _show_draw(self):
        self.footer.pack(side="bottom", fill="x", padx=px(23), pady=px(14))
        self.panel.pack(side="right", fill="y")
        self.scene.pack(fill="both", expand=True)

    def select(self, section):
        if self.phase not in ("ready", "results") or self.section == section or self.app.modal:
            return
        self.sound.stop()
        self.section = section
        for key, btn in self.tabs.items():
            btn.configure(variant="gold" if key == section else "night")
        if section == "draw":
            self.archive.stop()
            self.archive.pack_forget()
            self.hits = self.scene.hits
            self._show_draw()
        else:
            for widget in (self.scene, self.panel, self.footer):
                widget.pack_forget()
            self.archive.show(section)

    def _sound_label(self):
        enabled = self.app.preferences.draw_sound
        self.audio.configure(text="音效开" if enabled else "已静音", icon="sound" if enabled else "mute")

    def _toggle_sound(self):
        prefs = self.app.preferences
        prefs.draw_sound = not prefs.draw_sound
        self.app._save_preferences()
        self._sound_label()
        if prefs.draw_sound:
            self._play([Cue(0, "r", .7)])
        else:
            self.sound.stop()

    def _play(self, cues):
        if self.app.preferences.draw_sound:
            self.sound.play(cues)

    def _buttons(self, *options):
        for child in self.actions.winfo_children():
            child.destroy()
        for title, command, variant, icon in options:
            RoundedButton(self.actions, title, command, variant=variant, icon=icon,
                          min_width=px(122)).pack(side="left", padx=(px(10), 0))

    def _odds(self, _event=None):
        canvas = self.panel
        width, height = canvas.winfo_width(), canvas.winfo_height()
        if min(width, height) < 10:
            return
        canvas.delete("all")
        pad = px(20)
        def text(x, y, value, size=9, color=INK, bold=False, anchor="w"):
            canvas.create_text(x, y, text=value, fill=color, anchor=anchor, font=ui_font(size, bold))
        y = pad
        # Reserve space for the full odds table even on smaller laptop displays.
        count = len(self.pool.groups) if self.pool else 5
        cover_h = min(px(120), height - px(162) - count * px(33))
        if self.cover and cover_h >= px(48):
            size = width - 2*pad, cover_h
            picture = ImageOps.fit(self.cover, size, Image.Resampling.LANCZOS)
            self.cover_photo = ImageTk.PhotoImage(round_corners(picture, px(10)))
            canvas.create_image(pad, y, image=self.cover_photo, anchor="nw")
            y += cover_h + px(14)
        text(pad, y + px(9), fit_text(self.pack_info.title, measure_font(10, True), width-2*pad),
             10, INK, True)
        y += px(37)
        text(pad, y, "本包概率", 10, LILAC, True)
        if not self.pool:
            text(pad, y + px(38), "读取失败" if self.error else "正在读取全部卡片…", 9, MUTED)
            return
        text(width-pad, y, f"共 {self.pool.size} 张", 9, MUTED, anchor="e")
        y += px(22)
        row = min(px(53), (height - y - px(85)) // count)
        for code, group in self.pool.groups.items():
            rate = self.pool.percentage(code)
            color = PALETTES[code][0]
            text(pad, y + px(9), NAMES[code], 10, color, True)
            text(pad+px(53), y + px(9), f"{len(group)} 张", 9, MUTED)
            text(width-pad, y + px(9), f"{rate:.2f}%", 10, INK, True, "e")
            if row >= px(31):
                line = y + px(25)
                for length, fill in ((1., "#383352"), (rate/100, color)):
                    canvas.create_line(pad, line, pad+(width-2*pad)*length, line, fill=fill,
                                       width=px(3), capstyle="round")
            y += row
        if self.pool.unknown:
            text(pad, height-px(66), f"未识别 {self.pool.unknown} 张，计入 N 档", 8, MUTED)
        text(pad, height-px(44), "同档等概率 · 每抽独立", 9, LILAC)
        text(pad, height-px(22), "可重复 · 无保底 · 不受筛选影响", 9, MUTED)

    def _load(self):
        self.phase = "loading"
        self.error = None
        self._buttons()
        self.scene.set_status("正在读取完整卡池…")
        self._odds()
        self.jobs.put(("pool", self.key, self.pack_info, self.cancelled))

    def _stored_pool(self):
        try:
            items = self.app.draw_log.catalog(self.key)
        except (sqlite3.Error, OSError, TypeError, ValueError):
            items = []
        if items:
            self._build_pool(items)
        else:
            self._load()

    def _failed(self, reason):
        self.phase = "error"
        self.error = reason
        self.stats.configure(text="卡池暂不可用")
        self.scene.set_status(fit_text(reason, measure_font(11, True), max(px(370), self.scene.winfo_width()-px(30))))
        self._buttons(("重新读取", self._load, "night", "refresh"))
        self._odds()

    def _build_pool(self, items):
        try:
            self.pool = DrawPool(items)
        except ValueError as exc:
            self._failed(str(exc))
            return
        if not self.saved:
            self.app.draw_pools[self.key] = self.pool
        self._ready()

    def _ready(self):
        try:
            self.pool.restore(self.app.draw_log.counts(self.key))
        except (sqlite3.Error, OSError):
            self._failed("本机记录暂时无法读取，请检查存储空间与权限")
            self._buttons(("重试", self._ready, "night", "refresh"))
            return
        self.phase = "ready"
        self.scene.set_status("本机卡池   ·   选择单抽或十连" if self.saved else "选择单抽或十连，揭晓你的卡片")
        self._odds()
        self._controls()
        self.select(self.target)

    def _controls(self):
        for btn in self.tabs.values():
            btn.configure(state="normal")
        self.stats.configure(text=f"累计 {self.pool.total} 抽     ·     已收集 {len(self.pool.seen)} / {self.pool.size}")
        self._buttons(("单抽", lambda: self.draw(1), "night", "spark"),
                      ("十连抽", lambda: self.draw(10), "gold", "stack"))

    def draw(self, count):
        if self.phase not in ("ready", "results") or self.section != "draw":
            return
        # Commit the whole round once. Skipping, resizing, and image retries only change presentation.
        try:
            self.hits = self.app.draw_log.draw(self.pack_info, self.pool, count)
        except (sqlite3.Error, OSError):
            self.stats.configure(text="本轮未抽取，请检查本地存储后重试")
            return
        self.changed = True
        self.phase = "waiting"
        self.sound.stop()
        for key in ("album", "history"):
            self.tabs[key].configure(state="disabled")
        self.round_cancel.set()
        self.round_cancel = threading.Event()
        self.round_no += 1
        self.scene.motion.enabled = motion_enabled()
        self.scene.deal(self.hits)
        self.scene.complete = len(self.pool.seen) == self.pool.size and any(h.new for h in self.hits)
        self._buttons(("跳过动效", self.skip, "night", None))
        self.stats.configure(text="正在准备卡面…")
        self.pending = {hit.item.id for hit in self.hits}
        # Fetch the card that will fill the spotlight first, at preview resolution.
        order = (self.scene.best, *self.hits)
        for hit in {h.item.id: h for h in order}.values():
            item = hit.item
            large = count == 1 or hit.tier in ("ur", "limited")
            urls = (item.medium_uri, item.uri, item.small_uri) if large else (
                item.small_uri, item.medium_uri, item.uri)
            self._image("item", (self.round_no, item.id), urls, large)
        if not self.scene.motion.enabled:
            self.skip()
        elif not self.pending:
            self._start()
        else:
            self.scene.redraw()
            self.wait_job = self.after(850, self._start)

    def _start(self):
        if self.wait_job:
            self.after_cancel(self.wait_job)
            self.wait_job = None
        if self.phase == "waiting":
            self.phase = "playing"
            self.stats.configure(text="星光揭晓中…")
            self.scene.reveal(self._play)

    def skip(self):
        if self.phase not in ("waiting", "playing"):
            return
        if self.wait_job:
            self.after_cancel(self.wait_job)
            self.wait_job = None
        self.sound.stop()
        if not self.scene.motion.enabled:
            name = "complete" if self.scene.complete else self.scene.best.tier
            gain = {"complete": .78, "ur": .83, "limited": .83}.get(name, .7)
            self._play([Cue(0, name, gain)])
        self.scene.skip()

    def _settled(self):
        self.phase = "results"
        self._controls()

    def preview(self, index):
        if (self.phase == "results" or self.section != "draw") and self.app.modal is None:
            self.cursor = index
            self.app._open_card_preview(self.hits[index].item)

    def request_thumbnails(self, serial, rows):
        stop = threading.Event()
        for item in {h.item.id: h.item for h in rows if h.item.id in self.pool.seen}.values():
            self._image("album", (serial, item.id), (item.small_uri, item.medium_uri, item.uri), stop=stop)
        return stop

    def _image(self, kind, key, urls, large=False, stop=None):
        urls = [url for url in dict.fromkeys(urls) if url]
        if not urls:
            if kind == "item":
                self.pending.discard(key[1])
            return
        for url in (urls[:2] if large else urls):
            if url in self.app.image_cache:
                self._receive(kind, key, self.app.image_cache[url])
                return
        self.jobs.put((kind, key, urls, stop or (self.round_cancel if kind == "item" else self.cancelled)))

    def _receive(self, kind, key, data):
        if kind == "album" and key[0] != self.archive.serial:
            return
        if kind == "item":
            if key[0] != self.round_no:
                return
            self.pending.discard(key[1])
        if not data:
            return
        try:
            image = decode_preview_image(data, (px(580), px(810)))
        except (ValueError, OSError):
            return
        if kind == "cover":
            self.cover = image
            self._odds()
        elif kind == "album":
            self.archive.put(key[1], image)
        else:
            self.scene.put(key[1], image)

    def _poll(self):
        try:
            while True:
                kind, key, source, value, error = self.messages.get_nowait()
                if kind == "pool":
                    if error:
                        self._failed(error)
                    else:
                        self._build_pool(value.items)
                        if not self.pack_info.preview_uri:
                            self._image("cover", None, (value.cover_uri,))
                else:
                    if value:
                        self.app._cache_image(source, value)
                    self._receive(kind, key, value)
        except queue.Empty:
            pass
        if self.phase == "waiting" and not self.pending:
            self._start()
        if self.phase == "playing" and not motion_enabled():
            self.skip()
        self.poll = self.after(50 if self.phase in ("loading", "waiting", "playing") else 130, self._poll)

    def escape(self):
        if self.phase in ("waiting", "playing"):
            self.skip()
        elif self.section != "draw":
            self.select("draw")
        else:
            self.close()

    def close(self):
        if self.app.modal:
            self.app._close_modal()
        self.cancelled.set()
        self.archive.stop()
        self.sound.stop()
        self.round_cancel.set()
        for _ in range(self.workers):
            self.jobs.put(None)
        if self.poll:
            self.after_cancel(self.poll)
        if self.wait_job:
            self.after_cancel(self.wait_job)
        self.scene.close()
        self.app.draw_window = None
        self.grab_release()
        self.destroy()
        if self.changed and not self.app.closed:
            self.app._render_packs(keep_pixels=True)
