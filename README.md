# Mototáxi em Dia (nome provisório)

Aplicativo Android para base de mototáxi: o robô atende o passageiro no WhatsApp Business e anota a corrida; a secretária comanda a
fila de motoqueiros. Sem servidor e sem IA. O desenho está em [docs/DESENHO.md](docs/DESENHO.md).

Nasceu do Adega Flow 0.4.62 (commit `4c9a9bc4`, versão que estava no ar). O pacote do código continua
`com.barberflow.app`; o que identifica o aplicativo é o `applicationId` `com.mototaxiemdia.app`.

Em `android-app/licensing-keys.json` fica só a parte pública da chave de ativação, a que confere o código. A parte que cria códigos
nunca entra aqui, nem a assinatura da versão oficial.

Montar e testar: JDK 17, `.\gradlew.bat --no-daemon :android-app:assembleDebug`. No Windows, os testes precisam de
`$env:JAVA_TOOL_OPTIONS = '-Djava.io.tmpdir=C:\rt'`.

Chave, senha, telefone de verdade e dado de cliente nunca entram aqui.
