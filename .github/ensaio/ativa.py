"""Chave descartavel do ensaio. Nasce e morre na rodada; nunca e a chave de venda.

ativa.py chave ARQUIVO.pem licensing-keys.json   cria a chave (se faltar) e poe a parte publica no aplicativo do ensaio
"""
import base64
import datetime
import json
import os
import sys
import uuid

from cryptography.hazmat.primitives import hashes, serialization as s
from cryptography.hazmat.primitives.asymmetric import ec, utils

LETRAS = '0123456789ABCDEFGHJKMNPQRSTVWXYZ'
KID = 'ensaio-descartavel'


def le(pem):
    with open(pem, 'rb') as f:
        return s.load_pem_private_key(f.read(), None)


def chave(pem, destino):
    if not os.path.exists(pem):
        nova = ec.generate_private_key(ec.SECP256R1())
        with open(pem, 'wb') as f:
            f.write(nova.private_bytes(s.Encoding.PEM, s.PrivateFormat.PKCS8, s.NoEncryption()))
    publica = le(pem).public_key().public_bytes(s.Encoding.DER, s.PublicFormat.SubjectPublicKeyInfo)
    with open(destino, 'w') as f:
        json.dump({KID: base64.b64encode(publica).decode()}, f)


def ativa(codigo, pem):
    limpo = codigo.upper().replace('-', '')
    valor = 0
    for letra in limpo[:26]:
        valor = valor * 32 + LETRAS.index(letra)
    aparelho = str(uuid.UUID(int=valor >> 2))

    def b(dado):
        return base64.urlsafe_b64encode(dado).rstrip(b'=').decode()

    agora = (datetime.datetime.now(datetime.timezone.utc) - datetime.timedelta(minutes=1)).strftime('%Y-%m-%dT%H:%M:%SZ')
    topo = b(json.dumps({'alg': 'ES256', 'typ': 'JWT', 'kid': KID}, separators=(',', ':')).encode())
    corpo = b(json.dumps({
        'version': 1, 'licenseId': str(uuid.uuid4()), 'businessId': aparelho, 'deviceId': aparelho,
        'plan': 'lifetime', 'status': 'active', 'issuedAt': agora, 'expiresAt': None,
    }, separators=(',', ':')).encode())
    r, t = utils.decode_dss_signature(le(pem).sign(f'{topo}.{corpo}'.encode(), ec.ECDSA(hashes.SHA256())))
    return f"{topo}.{corpo}.{b(r.to_bytes(32, 'big') + t.to_bytes(32, 'big'))}"


if __name__ == '__main__':
    if sys.argv[1] == 'chave':
        chave(sys.argv[2], sys.argv[3])
