import threading

def sistem_bildirimi(b, m):
    def _notify():
        try:
            from plyer import notification
            notification.notify(title=b, message=m, app_name="LabMate", timeout=5)
        except Exception:
            print(f"[BILDIRIM] {b}: {m}")
    threading.Thread(target=_notify, daemon=True).start()
