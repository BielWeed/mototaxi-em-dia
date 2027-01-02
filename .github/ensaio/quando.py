"""Abre a tela em que a atendente combina o dia antes do valor, com letra comum e com letra grande, e salva. Tudo com dados inventados."""
import sys
import time

from celular import *  # noqa: F403


def tem(t):
    return any(t in x for x in textos())


def sobe():
    for _ in range(5):
        sh('input swipe 540 700 540 1700 200')
    time.sleep(.8)


def solta_teclado():
    if 'mInputShown=true' in sh('dumpsys input_method'):
        sh('input keyevent 4')
        time.sleep(1)


def escreve(rotulo_campo, valor, nome):
    """Toca no campo que fica logo abaixo do nome dele, como a pessoa faz, e guarda a foto com o teclado aberto."""
    for _ in range(5):
        nos = arvore()
        nome_y = [int(re.findall(r'\d+', n.get('bounds'))[1]) for n in nos if rotulo(n).startswith(rotulo_campo)]
        caixas = [n for n in nos if n.get('class') == 'android.widget.EditText']
        abaixo = [n for n in caixas if nome_y and int(re.findall(r'\d+', n.get('bounds'))[3]) >= nome_y[0]]
        if abaixo:
            break
        sh('input swipe 540 1500 540 1000 300')
        time.sleep(.8)
    else:
        return confere(f'campo {rotulo_campo} na tela', False)
    aperta(min(abaixo, key=lambda n: int(re.findall(r'\d+', n.get('bounds'))[1])))
    foto(f'{nome}-teclado')
    sh(f"input text '{valor}'")
    time.sleep(.6)
    solta_teclado()


def abre_corrida():
    sh('input keyevent 4')
    sh(f'am force-stop {APP}')
    abre()
    time.sleep(3)
    aba('Base')
    sobe()
    toca('Combinar valor')
    time.sleep(1.5)


def olha(nome):
    abre_corrida()
    print(nome, 'TELA', textos())
    foto(f'{nome}-1-abriu')
    for _ in range(6):
        if tem('Para quando é a corrida?'):
            break
        sh('input swipe 540 1500 540 1000 300')
        time.sleep(.8)
    confere(f'{nome}: pergunta do dia aparece', tem('Para quando é a corrida?'))
    foto(f'{nome}-2-pergunta')
    toca('Outro dia')
    solta_teclado()
    print(nome, 'OUTRO DIA', textos())
    foto(f'{nome}-3-outro-dia')
    escreve('Valor', '15', f'{nome}-4-valor')
    toca('Salvar valor')
    time.sleep(1)
    foto(f'{nome}-5-sem-dia')
    print(nome, 'SEM DIA', textos())
    confere(f'{nome}: sem dia e hora nao salva', tem('Salvar valor'))


sh('settings put secure show_ime_with_hard_keyboard 1')
adb('push', 'base-falta-dia.json', '/sdcard/Download/base-falta-dia.json')
sh('content call --uri content://media --method scan_volume --arg external_primary')
abre()
aba('Ajustes')
for passo in ('Mais ajustes', 'Cópia de segurança', 'Restaurar cópia'):
    toca(passo)
time.sleep(4)
if not tem('base-falta-dia'):
    toca('Show roots')
    toca('Downloads')
    time.sleep(2)
toca(next(t for t in textos() if 'base-falta-dia' in t))
time.sleep(2)
aperta([n for n in arvore() if rotulo(n) == 'Restaurar'][-1])
time.sleep(6)

olha('comum')
sh('settings put system font_scale 2.0')
time.sleep(4)
olha('grande')
sh('settings put system font_scale 1.0')
time.sleep(4)
abre_corrida()
toca('Amanhã')
escreve('Hora', '1730', 'fim-1-hora')
print('HORA 1730', textos())
foto('fim-2-hora')
escreve('Valor', '15', 'fim-3-valor')
toca('Salvar valor')
time.sleep(2)
foto('fim-4-salvou')
print('SALVOU', textos())
confere('depois de salvar, sai da pergunta', not tem('Para quando é a corrida?'))
aba('Corridas')
lista = textos()
print('CORRIDAS', lista)
foto('fim-5-corridas')
confere('corrida marcada para amanha 17:30', any('17:30' in t for t in lista))
queda = sh('logcat -d -b crash')
confere('nenhuma queda do aplicativo', f'Process: {APP}' not in queda)
if falhas:
    print(queda[-3000:])
    sys.exit(f'FALHARAM {len(falhas)}: {falhas}')
print('TELA CERTA')
