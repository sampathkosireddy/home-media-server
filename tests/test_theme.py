from mediaserver import theme


def test_palette_from_bytes():
    # Light3, Light2, Light1, Accent, Dark1, Dark2, Dark3, unused (RGBA each)
    data = bytes.fromhex("B2E7EB00 90C8D100 4A97AE00 3E7C9100 30637800 1F445800 0B203300 88179800")
    assert theme.palette_from_bytes(data) == [
        "#b2e7eb", "#90c8d1", "#4a97ae", "#3e7c91", "#306378", "#1f4458", "#0b2033"]
    assert theme.palette_from_bytes(b"short") is None
    assert theme.palette_from_bytes(None) is None


def test_accent_css_uses_winui_shades():
    css = theme.accent_css({"light": "#306378", "dark": "#90c8d1", "text-light": "#1f4458", "text-dark": "#b2e7eb"})
    assert css == (":root{--accent-light:#306378;--accent-dark:#90c8d1;"
                   "--accent-text-light:#1f4458;--accent-text-dark:#b2e7eb}")


def test_accent_falls_back_to_windows_blue(monkeypatch):
    monkeypatch.setattr(theme.sys, "platform", "linux")
    assert theme.accent_colors() == theme.DEFAULT_ACCENT


def test_page_gets_the_accent(ctx):
    from mediaserver.controller import BackgroundTasks, ServerController
    from mediaserver.ui_api import create_ui_app

    app = create_ui_app(ctx, ServerController(ctx), BackgroundTasks(ctx), "tok")
    app.config["ALLOWED_HOSTS"] = {"localhost"}
    html = app.test_client().get("/").get_data(as_text=True)
    assert "{{ACCENT_CSS}}" not in html and "{{TOKEN}}" not in html
    assert "--accent-light:#" in html
