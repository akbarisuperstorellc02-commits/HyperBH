"""HyperBH isolated yt-dlp bridge.

The Android wrapper's CLI adapter drops unknown flags, so HyperBH calls yt-dlp
through this small Python bridge for format discovery, fragment concurrency,
and structured live progress. It never touches the native Rust downloader.
"""
import json
import yt_dlp


def _format_rows(info):
    rows = []
    for item in info.get("formats") or []:
        format_id = str(item.get("format_id") or "")
        if not format_id:
            continue
        height = int(item.get("height") or 0)
        ext = str(item.get("ext") or "")
        note = str(item.get("format_note") or "")
        resolution = str(item.get("resolution") or (str(height) + "p" if height else "Audio"))
        label = " • ".join(part for part in (resolution, ext, note) if part)
        rows.append({
            "format_id": format_id,
            "label": label or format_id,
            "ext": ext,
            "height": height,
            "note": note,
            "has_video": item.get("vcodec") not in (None, "none"),
            "has_audio": item.get("acodec") not in (None, "none"),
        })
    rows.sort(key=lambda row: (row["height"] > 0, row["height"], row["has_audio"]), reverse=True)
    return rows


def list_formats_json(url):
    options = {
        "quiet": True,
        "no_warnings": True,
        "skip_download": True,
        "noplaylist": True,
    }
    with yt_dlp.YoutubeDL(options) as ydl:
        info = ydl.extract_info(url, download=False)
    return json.dumps(_format_rows(info), ensure_ascii=False)


def download(url, output_template, format_id, callback, control, concurrent_fragments=8):
    def progress_hook(data):
        if control is not None and not control.checkpoint():
            raise yt_dlp.utils.DownloadError("Download cancelled by user")
        status = data.get("status")
        fragment_index = int(data.get("fragment_index") or 0)
        fragment_count = int(data.get("fragment_count") or 0)
        output_path = str(data.get("filename") or "")
        temp_path = str(data.get("tmpfilename") or "")
        speed = data.get("speed")
        try:
            # Report file paths on both downloading and finished events so the
            # Android queue can safely offer removal after completion/cancellation.
            control.reportMetrics(int(speed or 0), fragment_index, fragment_count, output_path, temp_path)
        except Exception:
            pass
        if status != "downloading":
            return
        try:
            percent = float(str(data.get("_percent_str", "0%")).replace("%", "").strip())
        except Exception:
            percent = 0.0
        eta = int(data.get("eta") or 0)
        speed_line = ("at %.2fB/s" % speed) if isinstance(speed, (int, float)) and speed >= 0 else ""
        try:
            callback.onProgressUpdate(percent, eta, speed_line)
        except Exception:
            pass

    options = {
        "outtmpl": output_template,
        "format": format_id or "best",
        "noplaylist": True,
        "quiet": True,
        "no_warnings": False,
        # HLS/DASH fragments only; ordinary HTTP files may not use this setting.
        "concurrent_fragment_downloads": max(1, min(128, int(concurrent_fragments))),
        "progress_hooks": [progress_hook],
    }
    if control is not None and not control.checkpoint():
        return 1
    with yt_dlp.YoutubeDL(options) as ydl:
        return ydl.download([url])
