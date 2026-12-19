"""A paged collection and a chronological journal sharing the same card viewer."""
from __future__ import annotations

import sqlite3
import tkinter as tk
from datetime import datetime

from PIL import Image, ImageTk

from draw_art import card_back, star_stage
from draw_pool import NAMES
from draw_stage import INK, LILAC, PALETTES, frame_photo
from gallery_motion import Animator, ease_out, motion_enabled
from gallery_ui import RoundedButton, fit_text, label, measure_font, px, ui_font

PANEL = "#1c1837"
GOLD = "#ffda91"
PAGE = 10


class DrawArchive(tk.Frame):
    """Only load the pictures on the visible page, and never fetch locked fronts."""

    def __init__(self, window):
        super().__init__(window, bg=PANEL)
        self.window = window
        self.motion = Animator(self)
        self.serial = 0
        self.resize = None
        self.cancel = None
        self.section = ""
        self.page = 0
        self.tiles = []
        self.heading = tk.Frame(self, bg=PANEL)
        self.heading.pack(fill="x", padx=px(24), pady=px(10))
        foot = tk.Frame(self, bg=PANEL)
        foot.pack(fill="x", side="bottom", padx=px(24), pady=px(12))
        self.more = RoundedButton(foot, "", lambda: self.go(1), variant="night", small=True)
        self.more.pack(side="right")
        self.number = label(foot, "", 10, True, fg=GOLD)
        self.number.pack(side="right", padx=px(16))
        self.less = RoundedButton(foot, "", lambda: self.go(-1), variant="night", small=True)
        self.less.pack(side="right")
        self.hint = label(foot, "", 10, fg=LILAC, anchor="w")
        self.hint.pack(side="left", fill="x", expand=True, padx=(0, px(12)))
        self.canvas = tk.Canvas(self, highlightthickness=0, bd=0, bg="#161330", takefocus=True)
        self.canvas.pack(fill="both", expand=True)
        self.canvas.bind("<Configure>", self._schedule)
        self.canvas.bind("<Motion>", self._point)
        self.canvas.bind("<Leave>", lambda _: self._focus(None))
        self.canvas.bind("<Button-1>", self._click)
        self.canvas.bind("<Return>", lambda _: self._preview())
        self.canvas.bind("<FocusIn>", lambda _: self._focus(0))
        self.canvas.bind("<FocusOut>", lambda _: self._focus(None))
        for key, shift in (("Left", -1), ("Right", 1), ("Up", -5), ("Down", 5)):
            self.canvas.bind("<" + key + ">", lambda _, step=shift: self._move(step))
        self.canvas.bind("<Prior>", lambda _: self.go(-1))
        self.canvas.bind("<Next>", lambda _: self.go(1))
        self.canvas.bind("<MouseWheel>", lambda e: self.go(1 if e.delta < 0 else -1))

    def stop(self):
        self.motion.clear()
        self.serial += 1
        if self.cancel:
            self.cancel.set()
        if self.resize:
            self.after_cancel(self.resize)
            self.resize = None
        self.section = ""

    def show(self, section, selection="all", page=0):
        self.stop()
        self.section, self.selection, self.page = section, selection, page
        self.motion.enabled = motion_enabled()
        pool = self.window.pool
        self.album = section == "album"
        self.images = {}
        self.tiles = []
        self.focused = None
        self.pages = 1
        self.rows = ()
        self.message = ""
        for child in self.heading.winfo_children():
            child.destroy()
        if self.album:
            owned = len(pool.seen)
            for key, name, count in (("all", "全部", pool.size), ("owned", "已收集", owned),
                                     ("missing", "未收集", pool.size - owned)):
                RoundedButton(self.heading, f"{name}  {count}",
                              lambda k=key: self.show("album", k), small=True,
                              variant="gold" if key == selection else "night").pack(
                                  side="left", padx=(0, px(8)))
            caption = "✦   全套集齐   ✦" if owned == pool.size else f"收集进度    {owned} / {pool.size}"
            label(self.heading, caption, 11, True, fg=GOLD).pack(side="right")
            all_cards = pool.album(selection)
            self.pages = max(1, (len(all_cards) + PAGE - 1) // PAGE)
            self.rows = all_cards[page * PAGE:(page + 1) * PAGE]
            self.window.hits = pool.album("owned")
            self.message = "已经集齐全套卡片" if selection == "missing" else "还没有收集到卡片，去试试第一抽吧"
            self.tip = "点击已收集卡片查看大图，× 后为累计获得张数"
            self.less.configure(text="上一页")
            self.more.configure(text="下一页")
        else:
            try:
                size, rounds = self.window.app.draw_log.history(self.window.key, pool, page, 1)
                self.pages = max(1, size)
                self.message = "还没有抽卡记录"
                if rounds:
                    batch = rounds[0]
                    self.rows = batch.hits
                    stamp = datetime.fromtimestamp(batch.timestamp).strftime("%Y-%m-%d   %H:%M:%S")
                    title = "十连" if len(self.rows) == 10 else "单抽"
                    label(self.heading, f"第 {size - page} 轮    ·    {title}", 12, True, fg=INK).pack(side="left")
                    label(self.heading, stamp, 10, fg=LILAC).pack(side="left", padx=px(22))
                    fresh = sum(hit.new for hit in self.rows)
                    label(self.heading, f"首次获得  {fresh} 张", 11, True, fg=GOLD).pack(side="right")
                    if page:
                        RoundedButton(self.heading, "最新一轮", lambda: self.show("history"),
                                      variant="night", small=True).pack(side="right", padx=px(17))
            except (sqlite3.Error, OSError, ValueError, OverflowError):
                self.message = "暂时无法读取本地记录，请稍后重试"
            self.window.hits = self.rows
            self.tip = "按当时的抽取顺序展示   ·   NEW 表示当轮首次获得"
            self.less.configure(text="较新一轮")
            self.more.configure(text="较早一轮")
        self.number.configure(text=f"{page + 1} / {self.pages}")
        self.less.configure(state="normal" if page else "disabled")
        self.more.configure(state="normal" if page + 1 < self.pages else "disabled")
        self.hint.configure(text=self.tip if self.rows else "")
        self.pack(fill="both", expand=True)
        self._schedule()
        self.cancel = self.window.request_thumbnails(self.serial, self.rows)

    def go(self, delta):
        if self.section and 0 <= self.page + delta < self.pages:
            self.show(self.section, self.selection, self.page + delta)

    def _schedule(self, _event=None):
        if self.resize:
            self.after_cancel(self.resize)
        if self.section:
            self.resize = self.after(35, self._layout)

    def _layout(self):
        self.resize = None
        c = self.canvas
        width, height = c.winfo_width(), c.winfo_height()
        if min(width, height) < 50:
            return
        self.motion.clear()
        c.delete("all")
        self.tiles.clear()
        self.focused = None
        self.hint.configure(text=self.tip if self.rows else "")
        if getattr(self, "sky_size", None) != (width, height):
            self.sky_size = width, height
            sky = star_stage(width, height).convert("RGB")
            self.sky = ImageTk.PhotoImage(Image.blend(sky, Image.new("RGB", sky.size, "#100e29"), .53))
        c.create_image(0, 0, image=self.sky, anchor="nw")
        if not self.rows:
            c.create_text(width/2, height/2, text=self.message, font=ui_font(13, True), fill=INK)
            return
        cols = min(5, len(self.rows))
        rows = 1 if len(self.rows) <= 5 else 2
        step = min((width - px(42)) / 5, px(220))
        line = (height - px(10)) / rows
        h = int(min(line - px(51), step * (2.1 if cols == 1 else 1.28), px(394)))
        h = max(44, h)
        self.size = (round(h * .636), h)
        for i, hit in enumerate(self.rows):
            x = width / 2 + (i % 5 - (cols - 1) / 2) * step
            y = px(5) + (i // 5 + .5) * line - px(15)
            count = self.window.pool.counts.get(hit.item.id, 0)
            owned = count > 0 or not self.album
            name = fit_text(hit.item.title, measure_font(9, True), int(step - px(10)))
            tag = f"card{i}"
            obj = c.create_image(x, y, tags=tag)
            color = PALETTES[hit.tier][0]
            self.tiles.append((obj, None, x, y))
            self._photo(i)
            c.create_text(x, y + h/2 + px(24), text=name, fill=INK if owned else LILAC,
                          font=ui_font(9, True), tags=tag)
            badge = NAMES[hit.tier]
            if self.album:
                badge += f"  ×{count}" if owned else "  ·  未收集"
            elif hit.new:
                badge += "   NEW"
            bw = measure_font(8, True).measure(badge) / 2
            c.create_line(x-bw, y+h/2, x+bw, y+h/2, width=px(17), fill=color, capstyle="round", tags=tag)
            c.create_text(x, y+h/2, text=badge, fill="#20173c", font=ui_font(8, True), tags=tag)
            if self.motion.enabled:
                self._enter(tag, i)
        c.configure(cursor="")

    def _enter(self, tag, index):
        previous = px(16)
        self.canvas.move(tag, 0, previous)
        def lift(t):
            nonlocal previous
            y = round(px(16) * (1 - ease_out(t)))
            self.canvas.move(tag, 0, y - previous)
            previous = y
        self.motion.play(tag, 260, lift, delay_ms=index * 24)

    def _photo(self, i):
        obj, _, x, y = self.tiles[i]
        hit = self.rows[i]
        source = self.images.get(hit.item.id)
        image = frame_photo(source, self.size, hit.tier) if source else card_back(*self.size, hit.tier)
        photo = ImageTk.PhotoImage(image)
        self.tiles[i] = (obj, photo, x, y)
        self.canvas.itemconfigure(obj, image=photo)

    def put(self, item_id, source):
        self.images[item_id] = source
        for i in range(len(self.tiles)):
            if self.rows[i].item.id == item_id:
                self._photo(i)

    def _point(self, event):
        w, h = self.size if self.tiles else (0, 0)
        index = next((i for i, (_, _, x, y) in enumerate(self.tiles)
                      if abs(event.x - x) <= w / 2 + px(5)
                      and -h / 2 <= event.y - y <= h / 2 + px(34)), None)
        self._focus(index)

    def _focus(self, index):
        if self.focused == index or not self.tiles:
            return
        self.canvas.delete("highlight")
        self.focused = index
        if index is None:
            self.hint.configure(text=self.tip)
            self.canvas.configure(cursor="")
            return
        hit = self.rows[index]
        count = self.window.pool.counts.get(hit.item.id, 0)
        details = f"累计获得 {count} 次" if count else "尚未收集"
        if count and hit.item.id not in self.images:
            details += " · 卡面未载入"
        self.hint.configure(text=fit_text(f"{hit.item.title}   ·   {details}", measure_font(10),
                                          self.hint.winfo_width()))
        self.canvas.configure(cursor="hand2" if count else "")
        _, _, x, y = self.tiles[index]
        w, h = self.size
        self.canvas.create_rectangle(x-w/2-4, y-h/2-4, x+w/2+4, y+h/2+4,
                                     outline=GOLD, width=px(1), tags="highlight")
        self.canvas.tag_lower("highlight", f"card{index}")

    def _move(self, step):
        if self.tiles:
            self._focus(0 if self.focused is None else (self.focused + step) % len(self.tiles))

    def _click(self, event):
        self._point(event)
        self._preview()

    def _preview(self):
        if self.focused is None:
            return
        hit = self.rows[self.focused]
        if self.album and hit.item.id not in self.window.pool.seen:
            return
        if hit.item.id not in self.window.pool.items:
            self.hint.configure(text="这张卡已不在当前卡池中")
            return
        index = self.window.hits.index(hit) if self.album else self.focused
        self.window.preview(index)
