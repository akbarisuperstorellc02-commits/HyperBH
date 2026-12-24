"""HyperBH isolated yt-dlp bridge.

The Android wrapper's CLI adapter drops unknown flags, so HyperBH calls yt-dlp
through this small Python bridge for format discovery, fragment concurrency,
and structured live progress. It never touches the native Rust downloader.
"""
import json
import yt_dlp


def _format_rows(info):
    """Return selectable formats, keeping audio paired with video-only streams."""
    rows = []
    seen = set()
    for item in info.get("formats") or []:
        raw_id = str(item.get("format_id") or "")
        if not raw_id:
            continue

        height = int(item.get("height") or 0)
        ext = str(item.get("ext") or "")
        note = str(item.get("format_note") or "")
        has_video = item.get("vcodec") not in (None, "none")
        has_audio = item.get("acodec") not in (None, "none")

        # A video-only format must be paired with the best available audio.
        # Keep a fallback to the selected stream in case the site has no audio track.
        selectable_id = raw_id if has_audio or not has_video else "%s+bestaudio/%s" % (raw_id, raw_id)
        if selectable_id in seen:
            continue
        seen.add(selectable_id)

        resolution = str(item.get("resolution") or (str(height) + "p" if height else "Audio"))
        media_kind = "Video + audio" if has_video and has_audio else ("Video + best audio" if has_video else "Audio")
        label = " • ".join(part for part in (resolution, ext, note, media_kind) if part)
        rows.append({
            "format_id": selectable_id,
            "label": label or selectable_id,
            "ext": ext,
            "height": height,
            "note": note,
            "has_video": has_video,
            "has_audio": has_audio,
        })

    # Some direct media URLs are represented by a single top-level format instead
    # of an entries[] formats list. Expose that source rather than an empty picker.
    if not rows and info.get("url"):
        ext = str(info.get("ext") or "")
        height = int(info.get("height") or 0)
        resolution = str(info.get("resolution") or (str(height) + "p" if height else "Original media"))
        rows.append({
            "format_id": "best",
            "label": " • ".join(part for part in (resolution, ext, "Original media") if part),
            "ext": ext,
            "height": height,
            "note": "",
            "has_video": info.get("vcodec") not in (None, "none"),
            "has_audio": info.get("acodec") not in (None, "none"),
        })

    # Keep an explicit automatic choice at the top of the picker.
    rows.insert(0, {
        "format_id": "best",
        "label": "Best available • Automatic",
        "ext": "",
        "height": 0,
        "note": "Automatic",
        "has_video": True,
        "has_audio": True,
    })

    # Audio-only option is always useful when the extractor exposes audio.
    if any(row["has_audio"] for row in rows):
        rows.append({
            "format_id": "bestaudio/best",
            "label": "Audio only • Best available",
            "ext": "m4a",
            "height": 0,
            "note": "Audio only",
            "has_video": False,
            "has_audio": True,
        })

    rows.sort(
        key=lambda row: (
            row["height"] > 0,
            row["height"],
            row["has_video"] and row["has_audio"],
            row["has_audio"],
        ),
        reverse=True,
    )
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
        # Keep yt-dlp .part files and continue them after interruption or app restart.
        "continuedl": True,
        "nopart": False,
        "overwrites": False,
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
