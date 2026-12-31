"""Atualiza a versao antiga por cima e confere o que tem de continuar igual. Tudo com dados inventados."""
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as X

from ativa import ativa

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
    print('ACESSO', ligado, painel[:3])
    return ligado and bool(painel)


def liga_robo():
    for passo in ('Aceito', 'Ligar o robô agora', 'Permitir', 'Allow'):
        for _ in range(4):
            if passo in textos():
                toca(passo)
                time.sleep(2)
                break
            sh('input swipe 540 1600 540 900 300')
            time.sleep(.8)


def robo_ligado():
    aba('Ajustes')
    toca('Primeiros passos')
    toca('Ligar o robô')
    time.sleep(2)
    vistos = textos()
    for _ in range(3):
        sh('input swipe 540 1600 540 900 300')
        time.sleep(.8)
        vistos += textos()
    print('ROBO', list(dict.fromkeys(vistos)))
    return any('Desligar o robô' in t or 'está respondendo' in t for t in vistos), vistos


def base():
    aba('Base')
    time.sleep(1)
    return textos()


for c in ('settings put secure show_ime_with_hard_keyboard 0', 'settings put global window_animation_scale 0',
          'settings put global transition_animation_scale 0', 'settings put global animator_duration_scale 0',
          'cmd alarm set-timezone America/Sao_Paulo', 'input keyevent 82'):
    sh(c)

print('instala a antiga', adb('install', '-g', 'antiga.apk').decode()[-12:].strip(), versao())
sh(f'cmd notification allow_listener {OUVINTE}')
abre()
toca('Nome da base e cidade')
campo(0, 'Base%sCentral')
campo(1, 'Monte%sCarmelo')
toca('Salvar')
toca('Horário da base')
toca('Pronto')
toca('Motoqueiros')
toca('+ Novo motoqueiro')
campo(0, 'Lucas')
toca('Salvar')
toca('Voltar')
aba('Ajustes')
toca('Bairros e preços')
for lugar, preco in (('Batuque', '12'), ('Rodoviaria', '10')):
    toca('+ Novo bairro ou lugar')
    campo(0, lugar)
    campo(1, preco)
    toca('Salvar')
aba('Ajustes')
toca('Primeiros passos')
toca('Ligar o robô')
toca('Ativar o aparelho')
codigo = next(t for t in textos() if re.fullmatch(r'([0-9A-Z]{4}-){6}[0-9A-Z]{4}', t))
recebido = ativa(codigo, 'descartavel.pem')
aperta(campos()[-1])
for i in range(0, len(recebido), 40):
    sh(f"input text '{recebido[i:i + 40]}'")
    time.sleep(.3)
time.sleep(1)
confere('codigo digitado inteiro', campos()[-1].get('text') == recebido)
toca('Ativar')
time.sleep(3)
confere('versao antiga ativada', any('Ativado neste aparelho' in t for t in textos()))
foto('1-antiga-ativada')
if 'Próximo passo: ligar o robô' in textos():
    toca('Próximo passo: ligar o robô')
print('LIGAR', textos())
liga_robo()
foto('1b-antiga-robo')
antigo, _ = robo_ligado()
confere('robo ligado na antiga', antigo)
aba('Base')
toca('+ Chegou alguém')
toca('Chegou')
time.sleep(1)
antes = base()
print('BASE ANTES', antes)
confere('Lucas livre na antiga', 'LIVRES, NA ORDEM' in antes and any('Lucas' in t for t in antes))
foto('2-antiga-base')
confere('acesso as notificacoes na antiga', acesso())
guardado = sh(f'run-as {APP} sh -c "cd no_backup; md5sum *"')

print('atualiza por cima', adb('install', '-r', 'nova.apk').decode()[-12:].strip(), versao())
confere('versao nova instalada por cima', versao() == ['2', '0.1.1'])
abre()
time.sleep(6)
confere('arquivos da ativacao iguais', len(guardado) > 10 and sh(f'run-as {APP} sh -c "cd no_backup; md5sum *"') == guardado)
aba('Base')
depois = textos()
print('BASE DEPOIS', depois)
foto('3-nova-base')
confere('Lucas continua na fila', any('Lucas' in t for t in depois))
confere('aviso de falta de preco', any('Falta o preço da corrida' in t for t in depois))
toca(next(t for t in depois if 'Falta o preço da corrida' in t))
time.sleep(1)
precos = textos()
print('PRECOS', precos)
confere('bairros e precos antigos continuam', all(any(p in t for t in precos) for p in ('Batuque', 'Rodoviaria', '12', '10')))
toca('Preço normal da corrida')
campo(0, '9')
toca('Salvar')
time.sleep(1)
confere('preco normal salvo', any('R$ 9' in t for t in textos()))
foto('4-nova-precos')
aba('Base')
confere('aviso some depois do preco', not any('Falta o preço' in t for t in textos()))
foto('5-nova-base-com-preco')
aba('Ajustes')
foto('6-nova-ajustes')
novo, robo = robo_ligado()
foto('7-nova-ligar-robo')
confere('robo continua ligado', novo)
confere('nao pede ativacao de novo', not any(t in ('Ativar o aparelho', 'Ativar') for t in robo) and len(robo) > 2)
confere('acesso as notificacoes continua', acesso())
queda = sh('logcat -d -b crash')
confere('nenhuma queda do aplicativo', f'Process: {APP}' not in queda)
if falhas:
    print(queda[-3000:])
    sys.exit(f'FALHARAM {len(falhas)}: {falhas}')
print('TUDO CERTO')
