# CorridaFilter

App Android (Kotlin) que recusa automaticamente ofertas de corrida
com valor/km abaixo do mínimo definido. Se o valor for maior ou igual, não faz nada
e o motorista decide.

## Como abrir e instalar
1. Abra a pasta `CorridaFilter` no Android Studio (ele baixa o Gradle sozinho).
2. Rode no celular (Depuração USB) ou gere o APK em Build > Build APK(s).
3. No app: defina o valor mínimo, ligue "Recusar automaticamente" e toque em
   "Ativar serviço de acessibilidade" > Corrida Filter > Ativar.
   (Em alguns Androids: Configurações do app > ⋮ > "Permitir configurações restritas".)

## Diagnóstico
Ative "Modo de diagnóstico" na tela principal e abra o app de corrida. O painel
mostra os eventos recebidos, o pacote de origem, a quantidade de nós lidos, o
texto exposto à acessibilidade, o valor/km interpretado e se foi encontrado um
botão de recusa. Também examina janelas interativas separadas, como cartões ou
diálogos sobre o mapa. Em Android 11 ou superior, captura a tela e usa OCR local
(modelo incluído no APK) para ler ofertas sem texto acessível. Com a recusa
automática ligada, toca somente no X de fechar da oferta ou em um botão OCR
identificado como "Recusar" ou "Ignorar". Nunca toca em "Selecionar". Com a recusa automática desligada, o diagnóstico apenas
registra a decisão. O log mostra somente valor/km e se a oferta foi recusada, fica
no aparelho e pode ser apagado pelo botão "Limpar diagnóstico". A versão
instalada aparece no canto inferior direito.

## Por que gasta pouca bateria
- A AccessibilityService só processa eventos dos apps configurados; não mantém polling contínuo.
- `packageNames` limita eventos aos apps de corrida; outros apps não acordam o serviço.
- Com recusa automática ou diagnóstico ligados, captura a tela e executa OCR local a cada ~1,2 s.
- Debounce de 250 ms e limite de 400 nós por varredura.

## O que você precisa ajustar/testar
- `accessibility_service_config.xml`: confirme os pacotes (`com.ubercab.driver`, `com.app99.driver`).
- `RideParser.DECLINE_LABELS`: texto real do botão de recusar no seu app.
- `RideParser.PER_KM`: formato real em que o app mostra o valor/km.
  Use o "Accessibility Scanner" (Google) para ver os textos e descrições da tela de oferta.
- As ofertas somem em poucos segundos: teste com o app aberto numa corrida real/simulada.
