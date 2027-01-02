"""Comandos para mexer no celular simulado como uma pessoa mexeria."""
import re
import subprocess
import time
import xml.etree.ElementTree as X

APP = 'com.mototaxiemdia.app'
OUVINTE = f'{APP}/com.barberflow.app.messaging.WhatsAppNotificationService'
falhas = []


def adb(*a):
    return subprocess.run(['adb', '-s', 'emulator-5570', *a], capture_output=True).stdout


def sh(c):
    return adb('shell', c).decode('utf8', 'replace').replace('\r', '')


def arvore():
    for _ in range(6):
        sh('uiautomator dump /sdcard/u.xml')
        t = adb('exec-out', 'cat', '/sdcard/u.xml').decode('utf8', 'replace')
        try:
            return list(X.fromstring(t[t.index('<?xml'):]).iter('node'))
        except (ValueError, X.ParseError):
            time.sleep(1.5)
    return []


def rotulo(n):
    return n.get('text') or n.get('content-desc') or ''


def textos():
    return [t for t in map(rotulo, arvore()) if t]


def campos():
    return [n for n in arvore() if n.get('class') == 'android.widget.EditText']


def aperta(n):
    a = list(map(int, re.findall(r'\d+', n.get('bounds'))))
    sh(f'input tap {(a[0] + a[2]) // 2} {(a[1] + a[3]) // 2}')
    time.sleep(1.2)


def toca(t):
    for volta in range(8):
        achados = [n for n in arvore() if rotulo(n) == t]
        if achados:
            aperta(achados[0])
            return
        if volta:
            sh('input swipe 540 1600 540 900 300')
        time.sleep(1)
    foto('parou')
    raise SystemExit(f'NAO ACHEI "{t}" na tela {textos()}')


def campo(i, v):
    aperta(campos()[i])
    sh('input keyevent KEYCODE_MOVE_END')
    sh('input keyevent ' + ' '.join(['67'] * 40))
    sh(f"input text '{v}'")
    time.sleep(.6)


def foto(n):
    with open(f'fotos/{n}.png', 'wb') as f:
        f.write(adb('exec-out', 'screencap', '-p'))


def confere(nome, certo):
    print(('OK     ' if certo else 'FALHOU ') + nome)
    if not certo:
        falhas.append(nome)


def abre():
    sh(f'am start -n {APP}/com.barberflow.app.MainActivity')
    for _ in range(30):
        if textos():
            return
        time.sleep(2)


def aba(nome):
    for _ in range(6):
        t = textos()
        if 'Corridas' in t and 'Ajustes' in t:
            break
        toca('Voltar')
    toca(nome)


def versao():
    return re.findall(r'version(?:Code|Name)=(\S+)', sh(f'dumpsys package {APP}'))[:2]


def acesso():
    """O Android guarda o acesso as notificacoes e mantem o ouvinte ligado; so assim o robo le a mensagem."""
    ligado = APP in sh('settings get secure enabled_notification_listeners')
    painel = [x.strip() for x in sh('dumpsys notification').splitlines() if 'WhatsAppNotificationService' in x and 'ManagedServiceInfo' in x]
    print('ACESSO', ligado, painel[:3], sh('settings get secure enabled_notification_listeners')[:300], sh('dumpsys notification | grep -i -A6 "notification listeners"')[:900])
    return ligado


def base():
    aba('Base')
    time.sleep(1)
    return textos()
