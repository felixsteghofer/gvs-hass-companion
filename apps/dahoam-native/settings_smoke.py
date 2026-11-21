#!/usr/bin/env python3
"""AVD-only settings checks. A local stub exercises login UI without real HA credentials."""
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from threading import Thread
import json
import subprocess
from ui_smoke import adb, snapshot, tap, text, config, PKG, OUT


def enter(root, description, value):
    tap(text(root, description))
    adb('shell', 'input', 'keyevent', 'KEYCODE_MOVE_END')
    adb('shell', 'input', 'keyevent', *(['KEYCODE_DEL'] * 180))
    adb('shell', 'input', 'text', value)
    adb('shell', 'input', 'keyevent', '4')


def first_input(root, value):
    node = next(n for n in root.iter('node') if n.get('class') == 'android.widget.EditText')
    tap(node)
    adb('shell', 'input', 'text', value)
    adb('shell', 'input', 'keyevent', '4')


class LoginStub(BaseHTTPRequestHandler):
    def log_message(self, *_):
        pass

    def do_GET(self):
        if self.path == '/auth/providers':
            data = [{'type': 'homeassistant', 'id': None, 'name': 'AVD Test Provider'}]
            self.send_response(200)
            self.send_header('Content-Type', 'application/json')
            self.end_headers()
            self.wfile.write(json.dumps(data).encode())
        else:
            self.send_error(404)

    def do_POST(self):
        # Never accept credentials or create a session. Only serve a native form.
        if self.path == '/auth/login_flow':
            data = {'type': 'form', 'flow_id': 'avd-test', 'step_id': 'init', 'data_schema': [
                {'name': 'username', 'type': 'string'}, {'name': 'password', 'type': 'string'}]}
            self.send_response(200)
            self.send_header('Content-Type', 'application/json')
            self.end_headers()
            self.wfile.write(json.dumps(data).encode())
        else:
            self.send_error(400)

    def do_DELETE(self):
        self.send_response(200)
        self.end_headers()


def main():
    assert adb('shell', 'getprop', 'ro.kernel.qemu').strip() == b'1'
    adb('shell', 'am', 'force-stop', PKG)
    adb('shell', 'am', 'start', '-W', '-n', PKG+'/.MainActivity', '--ez', 'mock_knx', 'true', '--ez', 'mock_ha', 'true', '--ez', 'interaction_test', 'true')
    root = snapshot('settings-01-home')
    tap(text(root, '⚙  Einstellungen'))
    root = snapshot('settings-02-locations')
    tap(text(root, '+ Etage'))
    root = snapshot('settings-03-floor-form')
    tap(text(root, 'SPEICHERN'))
    root = snapshot('settings-04-empty-name')
    assert not any(f['name'] == '' for f in config()['floors'])
    first_input(root, 'Settings_Test_Floor')
    root = snapshot('settings-05-floor-name')
    tap(text(root, 'SPEICHERN'))
    root = snapshot('settings-06-floor-created')
    floor_id = next(f['id'] for f in config()['floors'] if f['name'] == 'Settings_Test_Floor')
    tap(text(root, 'Etagen filtern'))
    root = snapshot('settings-07-floor-choices')
    tap(text(root, 'Settings_Test_Floor'))
    root = snapshot('settings-08-filtered')
    tap(text(root, '+ Raum in dieser Etage'))
    root = snapshot('settings-09-room-form')
    first_input(root, 'Settings_Test_Room')
    root = snapshot('settings-10-room-name')
    tap(text(root, 'Raumsymbol'))
    root = snapshot('settings-11-symbols')
    tap(text(root, 'Schlafzimmer'))
    root = snapshot('settings-12-room-ready')
    tap(text(root, 'SPEICHERN'))
    root = snapshot('settings-13-room-created')
    room = next(r for r in config()['rooms'] if r['name'] == 'Settings_Test_Room')
    assert room['floor'] == floor_id and room['icon'] == 'bed'
    tap(text(root, 'Raum bearbeiten: Settings_Test_Room'))
    root = snapshot('settings-14-edit-room')
    tap(text(root, 'Raum-Etage'))
    root = snapshot('settings-15-move-room')
    tap(text(root, 'Ohne Etage'))
    root = snapshot('settings-16-move-ready')
    tap(text(root, 'SPEICHERN'))
    root = snapshot('settings-17-moved')
    assert next(r for r in config()['rooms'] if r['id'] == room['id'])['floor'] == ''
    tap(text(root, 'Etagen filtern'))
    root = snapshot('settings-18-filters')
    tap(text(root, 'Alle Etagen'))
    root = snapshot('settings-19-all-floors')
    enter(root, 'Räume suchen', 'Settings_Test_Room')
    root = snapshot('settings-20-search')
    tap(text(root, 'Raum bearbeiten: Settings_Test_Room'))
    root = snapshot('settings-21-delete-room')
    tap(text(root, 'ENTFERNEN'))
    root = snapshot('settings-22-confirm-room')
    tap(text(root, 'ENTFERNEN'))
    root = snapshot('settings-23-room-removed')
    assert not any(r['id'] == room['id'] for r in config()['rooms'])
    # Restart clears the transient search/filter; verify saved data and remove test floor.
    adb('shell', 'am', 'force-stop', PKG)
    adb('shell', 'am', 'start', '-W', '-n', PKG+'/.MainActivity', '--ez', 'mock_knx', 'true', '--ez', 'mock_ha', 'true', '--ez', 'interaction_test', 'true')
    root = snapshot('settings-24-restart')
    tap(text(root, '⚙  Einstellungen'))
    root = snapshot('settings-25-settings')
    tap(text(root, 'Etagen filtern'))
    root = snapshot('settings-26-filter')
    tap(text(root, 'Settings_Test_Floor'))
    root = snapshot('settings-27-test-floor')
    tap(text(root, 'Etage bearbeiten: Settings_Test_Floor'))
    root = snapshot('settings-28-edit-floor')
    tap(text(root, 'ENTFERNEN'))
    root = snapshot('settings-29-confirm-floor')
    tap(text(root, 'ENTFERNEN'))
    root = snapshot('settings-30-floor-deleted')
    assert not any(f['id'] == floor_id for f in config()['floors'])
    tap(text(root, 'Home Assistant'))
    root = snapshot('settings-31-ha-connected')
    text(root, 'Simulation · verbunden')
    assert text(root, 'Räume & Geräte synchronisieren').get('enabled') == 'true'
    # This preference contains only the server address, never auth preferences.
    original_server_pref = adb('exec-out', 'run-as', PKG, 'cat', 'shared_prefs/ha.xml')
    server = ThreadingHTTPServer(('127.0.0.1', 0), LoginStub)
    Thread(target=server.serve_forever, daemon=True).start()
    port = server.server_address[1]
    adb('reverse', f'tcp:{port}', f'tcp:{port}')
    try:
        tap(text(root, 'Verbindung einrichten'))
        root = snapshot('settings-32-ha-address')
        # Replace only the server field; no stored secrets accessed.
        node = next(n for n in root.iter('node') if n.get('class') == 'android.widget.EditText')
        tap(node)
        adb('shell', 'input', 'keyevent', 'KEYCODE_MOVE_END')
        adb('shell', 'input', 'keyevent', *(['KEYCODE_DEL'] * 180))
        adb('shell', 'input', 'text', f'http://127.0.0.1:{port}')
        adb('shell', 'input', 'keyevent', '4')
        root = snapshot('settings-33-local-login')
        tap(text(root, 'WEITER ZUR ANMELDUNG'))
        root = snapshot('settings-34-provider')
        tap(text(root, 'AVD Test Provider'))
        root = snapshot('settings-35-native-login')
        text(root, 'Benutzername')
        text(root, 'Passwort')
        assert all(n.get('class') != 'android.webkit.WebView' for n in root.iter('node'))
        tap(text(root, 'Abbrechen'))
        root = snapshot('settings-36-login-cancelled')
        text(root, 'Anmeldung erforderlich')
        assert not any(n.get('text') == 'Verbunden' for n in root.iter('node'))
    finally:
        adb('reverse', '--remove', f'tcp:{port}')
        server.shutdown()
        server.server_close()
        adb('shell', 'am', 'force-stop', PKG)
        subprocess.run(['adb', '-s', 'emulator-5580', 'shell', 'run-as', PKG, 'tee', 'shared_prefs/ha.xml'], input=original_server_pref, capture_output=True, check=True)
    adb('shell', 'am', 'force-stop', PKG)
    adb('shell', 'am', 'start', '-W', '-n', PKG+'/.MainActivity', '--ez', 'mock_knx', 'true', '--ez', 'mock_ha', 'true', '--ez', 'interaction_test', 'true')
    root = snapshot('settings-37-final')
    result = {'room_create_move_icon_delete': True, 'floor_filter_and_search': True,
              'required_name_validation': True, 'ha_simulation_status': True,
              'native_login_with_local_stub': True, 'cancelled_login_status': True,
              'real_ha_login_tested': False, 'physical_device_accessed': False}
    (OUT/'settings-result.json').write_text(json.dumps(result, indent=2))
    print(json.dumps(result))


if __name__ == '__main__':
    main()
