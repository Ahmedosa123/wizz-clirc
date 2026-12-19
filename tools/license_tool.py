# -*- coding: utf-8 -*-
"""Swap Bot — برنامج التفعيل (للمالك فقط).
يولّد كود تفعيل لأي جهاز بمدة صلاحية. المفتاح السري بيتحفظ على جهازك بس."""
import csv, hmac, hashlib, json, os, re, sys, time
import tkinter as tk
from tkinter import ttk, messagebox

APP = "SwapBotLicense"
BASE = os.path.join(os.environ.get("APPDATA") or os.path.expanduser("~/.config"), APP)
os.makedirs(BASE, exist_ok=True)
CFG = os.path.join(BASE, "config.json")
HIST = os.path.join(BASE, "history.csv")

BG, CARD, FG, SUB, GREEN, BLUE, RED = "#0F1115", "#181B22", "#E8EAED", "#9AA0A6", "#2EA043", "#3B82F6", "#E5484D"


def load_key():
    try:
        return json.load(open(CFG, encoding="utf-8")).get("key", "")
    except Exception:
        return ""


def save_key(k):
    json.dump({"key": k}, open(CFG, "w", encoding="utf-8"))


def make_code(secret, dev, days):
    exp = int(time.time() // 86400) + days
    dh = "%04X" % exp
    sig = hmac.new(secret.encode(), (dev + ":" + dh).encode(), hashlib.sha256).hexdigest().upper()[:8]
    return dh + "-" + sig, exp


def fix_clipboard_keys(root):
    """Ctrl+C/V/X/A بيشتغلوا حتى لو الكيبورد عربي، + قائمة كليك يمين."""
    acts = {86: "<<Paste>>", 67: "<<Copy>>", 88: "<<Cut>>"}

    def on_key(e):
        if e.state & 0x4 and e.keycode in acts:
            e.widget.event_generate(acts[e.keycode])
            return "break"
        if e.state & 0x4 and e.keycode == 65:
            try:
                e.widget.select_range(0, "end")
            except Exception:
                e.widget.tag_add("sel", "1.0", "end")
            return "break"

    menu = tk.Menu(root, tearoff=0)

    def popup(e):
        menu.delete(0, "end")
        for lbl, ev in (("لصق", "<<Paste>>"), ("نسخ", "<<Copy>>"), ("قص", "<<Cut>>")):
            menu.add_command(label=lbl, command=lambda ev=ev, w=e.widget: w.event_generate(ev))
        menu.tk_popup(e.x_root, e.y_root)

    for cls in ("Entry", "Spinbox", "Text"):
        root.bind_class(cls, "<Control-KeyPress>", on_key, add="+")
        root.bind_class(cls, "<Button-3>", popup, add="+")


def paste_into(widget):
    try:
        t = widget.clipboard_get().strip()
    except Exception:
        t = ""
    widget.delete(0, "end")
    widget.insert(0, t)


class App(tk.Tk):
    def __init__(self):
        super().__init__()
        self.title("Swap Bot — برنامج التفعيل")
        self.configure(bg=BG)
        self.geometry("760x640")
        self.minsize(700, 600)
        st = ttk.Style(self)
        try:
            st.theme_use("clam")
        except Exception:
            pass
        st.configure("Treeview", background=CARD, fieldbackground=CARD, foreground=FG, rowheight=26, borderwidth=0)
        st.configure("Treeview.Heading", background="#232733", foreground=FG)
        st.map("Treeview", background=[("selected", BLUE)])
        self.days = tk.IntVar(value=30)
        fix_clipboard_keys(self)
        self.build()
        self.load_history()
        if not load_key():
            self.after(300, self.ask_key)

    def lbl(self, parent, text, size=11, bold=False, color=FG):
        return tk.Label(parent, text=text, bg=parent["bg"], fg=color, font=("Segoe UI", size, "bold" if bold else "normal"))

    def btn(self, parent, text, color, cmd):
        return tk.Button(parent, text=text, command=cmd, bg=color, fg="white", activebackground=color, activeforeground="white",
                         relief="flat", font=("Segoe UI", 11, "bold"), padx=14, pady=6, cursor="hand2")

    def build(self):
        head = tk.Frame(self, bg=BG)
        head.pack(fill="x", padx=20, pady=(16, 6))
        self.lbl(head, "Swap Bot", 22, True).pack(side="left")
        self.lbl(head, "  برنامج التفعيل", 13, False, SUB).pack(side="left", pady=(8, 0))
        self.btn(head, "⚙ المفتاح السري", "#2A2F3A", self.ask_key).pack(side="right")

        card = tk.Frame(self, bg=CARD)
        card.pack(fill="x", padx=20, pady=8)
        inner = tk.Frame(card, bg=CARD)
        inner.pack(fill="x", padx=16, pady=14)

        self.lbl(inner, "رقم الجهاز (من التطبيق)", 10, False, SUB).grid(row=0, column=0, sticky="w")
        self.dev = tk.Entry(inner, font=("Consolas", 16), bg="#232733", fg=FG, insertbackground=FG, relief="flat", width=14)
        self.dev.grid(row=1, column=0, sticky="w", ipady=6, pady=(2, 10))
        self.dev.bind("<KeyRelease>", self.fix_dev)
        self.btn(inner, "📋 لصق", "#2A2F3A", lambda: (paste_into(self.dev), self.fix_dev())).grid(row=1, column=2, sticky="w", padx=(10, 0), pady=(2, 10))

        self.lbl(inner, "اسم العميل (اختياري)", 10, False, SUB).grid(row=0, column=1, sticky="w", padx=(18, 0))
        self.name = tk.Entry(inner, font=("Segoe UI", 12), bg="#232733", fg=FG, insertbackground=FG, relief="flat", width=24)
        self.name.grid(row=1, column=1, sticky="w", ipady=7, pady=(2, 10), padx=(18, 0))

        self.lbl(inner, "المدة", 10, False, SUB).grid(row=2, column=0, sticky="w")
        pr = tk.Frame(inner, bg=CARD)
        pr.grid(row=3, column=0, columnspan=2, sticky="w", pady=(2, 10))
        for d, t in ((1, "يوم"), (7, "أسبوع"), (30, "شهر"), (90, "3 شهور"), (365, "سنة")):
            tk.Radiobutton(pr, text=t, value=d, variable=self.days, bg=CARD, fg=FG, selectcolor="#232733",
                           activebackground=CARD, activeforeground=FG, font=("Segoe UI", 11)).pack(side="left", padx=(0, 12))
        tk.Label(pr, text="أو:", bg=CARD, fg=SUB).pack(side="left")
        sp = tk.Spinbox(pr, from_=1, to=3650, textvariable=self.days, width=6, font=("Segoe UI", 12),
                        bg="#232733", fg=FG, buttonbackground="#232733", relief="flat")
        sp.pack(side="left", padx=6)
        self.lbl(pr, "يوم", 10, False, SUB).pack(side="left")

        self.btn(inner, "توليد الكود", GREEN, self.generate).grid(row=4, column=0, sticky="w", pady=(4, 0))

        out = tk.Frame(self, bg=CARD)
        out.pack(fill="x", padx=20, pady=8)
        self.lbl(out, "الكود", 10, False, SUB).pack(anchor="w", padx=16, pady=(10, 0))
        self.code = tk.Label(out, text="—", bg=CARD, fg="#F59E0B", font=("Consolas", 26, "bold"))
        self.code.pack(anchor="w", padx=16)
        self.info = self.lbl(out, "", 10, False, SUB)
        self.info.pack(anchor="w", padx=16)
        bar = tk.Frame(out, bg=CARD)
        bar.pack(anchor="w", padx=16, pady=10)
        self.btn(bar, "نسخ الكود", BLUE, self.copy_code).pack(side="left")
        self.btn(bar, "نسخ رسالة جاهزة للعميل", "#2A2F3A", self.copy_msg).pack(side="left", padx=8)

        self.lbl(self, "السجل", 12, True).pack(anchor="w", padx=22, pady=(8, 2))
        cols = ("time", "name", "dev", "code", "until")
        self.tree = ttk.Treeview(self, columns=cols, show="headings", height=8)
        for c, t, w in zip(cols, ("التاريخ", "العميل", "الجهاز", "الكود", "ينتهي"), (130, 140, 110, 150, 100)):
            self.tree.heading(c, text=t)
            self.tree.column(c, width=w, anchor="center")
        self.tree.pack(fill="both", expand=True, padx=20, pady=(0, 16))
        self.tree.bind("<Double-1>", self.recopy)

    def fix_dev(self, _e=None):
        raw = re.sub(r"[^0-9A-Fa-f]", "", self.dev.get()).upper()[:8]
        v = raw[:4] + ("-" + raw[4:] if len(raw) > 4 else "")
        if v != self.dev.get():
            self.dev.delete(0, "end")
            self.dev.insert(0, v)

    def ask_key(self):
        w = tk.Toplevel(self)
        w.title("المفتاح السري")
        w.configure(bg=CARD)
        w.geometry("540x260")
        w.transient(self)
        w.grab_set()
        self.lbl(w, "الصق المفتاح السري (نفس قيمة SWAPBOT_LICENSE_SECRET في GitHub)", 10, False, SUB).pack(padx=16, pady=(16, 6))
        e = tk.Entry(w, font=("Consolas", 12), bg="#232733", fg=FG, insertbackground=FG, relief="flat", show="•", width=52)
        e.pack(padx=16, ipady=6)
        e.insert(0, load_key())
        e.focus_set()
        self.btn(w, "📋 لصق من الحافظة", BLUE, lambda: paste_into(e)).pack(pady=(6, 0))
        show = tk.BooleanVar()
        tk.Checkbutton(w, text="إظهار", variable=show, bg=CARD, fg=FG, selectcolor="#232733", activebackground=CARD,
                       command=lambda: e.config(show="" if show.get() else "•")).pack(anchor="w", padx=16, pady=4)

        def ok():
            k = e.get().strip()
            if len(k) < 16:
                messagebox.showerror("خطأ", "المفتاح قصير أوي")
                return
            save_key(k)
            w.destroy()

        self.btn(w, "حفظ", GREEN, ok).pack(pady=8)

    def generate(self):
        key = load_key()
        if not key:
            self.ask_key()
            return
        dev = self.dev.get().strip().upper()
        if not re.fullmatch(r"[0-9A-F]{4}-[0-9A-F]{4}", dev):
            messagebox.showerror("خطأ", "رقم الجهاز لازم يكون بالشكل XXXX-XXXX")
            return
        try:
            d = int(self.days.get())
            assert 1 <= d <= 3650
        except Exception:
            messagebox.showerror("خطأ", "المدة لازم تكون من 1 إلى 3650 يوم")
            return
        code, exp = make_code(key, dev, d)
        until = time.strftime("%Y-%m-%d", time.gmtime(exp * 86400))
        self.cur = (code, dev, until, self.name.get().strip())
        self.code.config(text=code)
        self.info.config(text=f"للجهاز {dev} — ينتهي {until} ({d} يوم)")
        row = (time.strftime("%Y-%m-%d %H:%M"), self.cur[3], dev, code, until)
        with open(HIST, "a", newline="", encoding="utf-8-sig") as f:
            csv.writer(f).writerow(row)
        self.tree.insert("", 0, values=row)
        self.copy_code()

    def copy_code(self):
        c = getattr(self, "cur", None)
        if not c:
            return
        self.clipboard_clear()
        self.clipboard_append(c[0])
        self.info.config(text=self.info.cget("text").split("  ✓")[0] + "  ✓ اتنسخ")

    def copy_msg(self):
        c = getattr(self, "cur", None)
        if not c:
            return
        self.clipboard_clear()
        self.clipboard_append(f"كود تفعيل Swap Bot:\n{c[0]}\n(للجهاز {c[1]} — ينتهي {c[2]})\nافتح التطبيق ◂ التفعيل ◂ الصق الكود ◂ تفعيل الكود.")
        self.info.config(text="✓ اتنسخت الرسالة")

    def recopy(self, _e):
        s = self.tree.selection()
        if s:
            v = self.tree.item(s[0], "values")
            self.cur = (v[3], v[2], v[4], v[1])
            self.code.config(text=v[3])
            self.info.config(text=f"للجهاز {v[2]} — ينتهي {v[4]}")
            self.copy_code()

    def load_history(self):
        if os.path.exists(HIST):
            rows = list(csv.reader(open(HIST, encoding="utf-8-sig")))
            for r in rows[-200:]:
                if len(r) == 5:
                    self.tree.insert("", 0, values=r)


if __name__ == "__main__":
    App().mainloop()
