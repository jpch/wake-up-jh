# Wake-up JH

Protótipo Android (Kotlin), **v0.1.0**, para um tablet dedicado. A câmara frontal deteta movimento localmente e controla o ecrã sem substituir a aplicação aberta (por exemplo, Home Assistant). Repositório privado; o APK descarrega-se diretamente nas [releases](https://github.com/jpch/wake-up-jh/releases).

> **Primeiro validar no tablet.** Não foi testado num dispositivo físico. Alguns fabricantes suspendem a câmara com o ecrã realmente apagado. Ser dono do dispositivo não elimina essa limitação. A v0.1.0 é uma pré-release de validação, não uma garantia de funcionamento em todos os tablets.

## O que faz

- Serviço em primeiro plano com notificação persistente e indicação de câmara do Android; não é um serviço escondido ao sistema.
- CameraX, resolução preferida 320×240 (o hardware pode escolher outra), grelha 32×24 de luminância; análise de cerca de 1 frame/s. A câmara pode captar mais frames, mas estes são descartados sem análise.
- Dois limiares configuráveis: **acender** (12% de células alteradas, por omissão) e **manter ligado** (3%). Um valor menor significa maior sensibilidade. Diferença mínima de luminância por célula: 20/255.
- Acende com movimento forte; enquanto ligado, movimento menor renova o tempo. Apaga após **30 segundos** sem movimento relevante (ajustável entre 5 e 3600 segundos).
- Não modifica definições de brilho: mantém o brilho automático/nativo. Não grava imagens nem transmite imagens, áudio, vídeo ou dados de rostos. Alterações globais de luz podem contar como movimento; não existe deteção de pessoas.
- Ícone abre definições sem PIN. Botão **Parar já** liberta a câmara e os wake locks.
- MQTT/Home Assistant **opcional e desligado de origem**. Funciona sem HA, sem broker e sem Internet.
- Nome configurável por tablet. UUID estável por instalação evita colisões mesmo com nomes iguais; mudar o nome não cria entidades duplicadas. Desinstalar/apagar dados cria uma nova identidade.

Não inclui browser, bloqueio de quiosque, PIN de manutenção, reconhecimento facial, controlo de bateria, exportação de definições, ajuste de luminosidade ou recuperação/relançamento da aplicação de fundo.

## Instalar e configurar (recomendado: dono do dispositivo)

**Aviso: a reposição de fábrica apaga os dados do tablet.** Faça cópias e execute estes passos manualmente apenas num tablet dedicado.

1. Repor o tablet de fábrica. Concluir a configuração sem adicionar contas Google/outras contas ou perfis de trabalho. Ativar opções de programador e depuração USB e ligar a um computador com `adb`.
2. Descarregar `wake-up-jh-v0.1.0-debug.apk` da release privada, com sessão iniciada no GitHub. Instalar (ou abrir o APK no tablet, permitindo instalação dessa origem):

   ```sh
   adb install wake-up-jh-v0.1.0-debug.apk
   adb shell dpm set-device-owner app.wakeupjh/.AdminReceiver
   ```

   O comando tem de terminar com sucesso. Se falhar, verificar contas/perfis existentes e requisitos do fabricante; poderá ser necessária nova reposição. A app **não** repõe nem assume o dispositivo automaticamente.
3. Abrir **Wake-up JH**, conceder **Câmara** e **Notificações**. Verificar que o estado indica `Dono: true`. O dono já tem a função de administrador; o botão de ativação não é necessário nesse caso.
4. Ativar deteção, ajustar tempo/sensibilidades, dar um nome ao tablet e premir **Guardar e aplicar**. Começa desativada por segurança. Aceder às definições do tablet para permitir execução sem restrições de bateria se o fabricante o exigir.
5. Abrir Home Assistant (ou qualquer outra app). O serviço não lança nem fecha essa app. O Home Assistant não é obrigatório.
6. Validar o checklist abaixo antes de deixar o tablet sem supervisão. Para um painel sem interação ao acordar, nas definições Android escolher bloqueio do ecrã **Nenhum** (não Deslizar/PIN/padrão): `lockNow()` pode exigir desbloqueio e a app não contorna o keyguard.

### Alternativa: apenas administrador do dispositivo

Sem repor de fábrica, abrir a app, tocar em **Ativar Administrador do dispositivo** e confirmar a autorização de bloquear o ecrã. Permite `DevicePolicyManager.lockNow()` em dispositivos que o suportem, mas não dá todas as isenções de dono. O arranque em segundo plano e o acesso à câmara podem ter mais restrições. Não existe root, Accessibility Service ou desativação de segurança do sistema.

Para remover: parar a deteção; em modo administrador, desativar a app nas definições de administradores do Android e desinstalar. Em modo dono pode ser necessária reposição de fábrica. Não há gestão remota nem função de limpeza do dispositivo nesta app.

## Reinício e limites Android

- API 26–34: o receiver `BOOT_COMPLETED` tenta retomar a deteção quando previamente ativada e autorizada. Restrições de permissões *while-in-use* / fabricante podem impedir a câmara; nesse caso abre-se manualmente a app e prime-se **Guardar e aplicar**.
- **Android 15+ (API 35+)**: o Android restringe serviços `camera` iniciados por `BOOT_COMPLETED`. A app publica uma notificação para retomar manualmente; **não promete arranque da câmara sem intervenção** nem contorna a restrição. Abrir a notificação e guardar/iniciar. Atualizações do APK seguem o mesmo caminho conservador.
- Se notificações forem recusadas, pode não aparecer o pedido de retoma: abrir pelo ícone. Um *force stop* pelo Android impede arranque por boot até voltar a abrir a app.
- O serviço usa `foregroundServiceType="camera"`, permissão `FOREGROUND_SERVICE_CAMERA`, `CAMERA` em runtime e `POST_NOTIFICATIONS` em Android 13+. Só começa a partir de uma ação visível ou de um contexto que o SO permita.
- O despertar usa um wake lock de ecrã (API legada ainda disponível; compatibilidade física a validar), com a permissão `TURN_SCREEN_ON`; não abre atividades sobre a app anterior. Desligar usa `lockNow()` e requer administrador ativo.
- Um wake lock parcial mantém a análise enquanto o ecrã está apagado. **Poupa o ecrã, não garante poupar bateria**: câmara/CPU consomem energia e podem aquecer. Destina-se a um tablet alimentado e com o limite de carga do próprio fabricante.

Referências: [tipos FGS](https://developer.android.com/develop/background-work/services/fgs/service-types), [restrições Android 15](https://developer.android.com/about/versions/15/behavior-changes-15), [restrições de arranque](https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start).

## Home Assistant opcional (MQTT Discovery)

1. Ter um broker e a integração MQTT do HA configurados. A app não instala nem altera o HA/broker.
2. Em Android 17+, conceder **Acesso à rede local / Dispositivos nas proximidades** quando pedido (só para MQTT; a deteção local não precisa). Ativar MQTT, indicar DNS/IPv4 (sem `mqtt://`), porta, utilizador e palavra-passe; guardar. TLS vem **ligado** e valida cadeia e nome do servidor. Usar um certificado confiável pelo sistema, por exemplo de uma CA pública; certificados autoassinados não são aceites automaticamente. Não existe botão de ignorar certificados.
3. Discovery publica `binary_sensor` de movimento e `switch` do ecrã em `homeassistant/...`. Availability/LWT retido usa `online`/`offline`. O sensor volta a OFF cerca de 2 segundos após o último frame com movimento (independente dos 30 segundos de ecrã).
4. Tópicos de estado/comando: `wakeupjh/<UUID>/motion/state`, `screen/state`, `screen/set`, `availability`. Comandos exatos `ON` ou `OFF`, não retidos. Comandos retidos ou demasiado longos são ignorados. A app volta a publicar discovery/estado ao reconectar.
5. `ON` acende e inicia o temporizador normal. `OFF` apaga, mas **não desativa a deteção**: o próximo movimento forte pode voltar a acender. Para desligar permanentemente, desativar deteção na app.
6. Dar a cada tablet credenciais próprias e ACL: publicar apenas nos seus tópicos de estado/discovery e subscrever apenas o respetivo `screen/set`; o utilizador HA publica nesse comando e lê estados. Quem controlar esse tópico pode acordar/bloquear o tablet. Broker em falta não interfere com a deteção local.

Desligar TLS é uma opção explícita para LAN de confiança (habitualmente porta 1883). TCP MQTT usa sockets Java e não fica bloqueado pela política HTTP `usesCleartextTraffic=false`: nesse modo credenciais/estado/comandos circulam sem cifra. Não usar em redes públicas. Ao desativar MQTT, o cliente anterior desliga e anuncia offline; entidades discovery retidas podem permanecer indisponíveis até remoção manual no HA/broker. Não se transmite o nome/password fora do broker escolhido. IPv6 e gestão de certificados privados não fazem parte deste protótipo.

## Checklist de validação no tablet — gate de compatibilidade

Registar modelo e versão Android privadamente; não publicar identificadores pessoais.

- [ ] Com HA/MQTT desligado, iniciar, voltar à app de painel e verificar notificação/indicador de câmara.
- [ ] Sem movimento: o ecrã apaga ao fim de 30s; sem flash de outra atividade nem alteração de brilho.
- [ ] Ecrã apagado durante pelo menos 5 minutos: passar à frente; volta a acender e mostra o painel anterior, sem PIN. Repetir 20 ciclos.
- [ ] O contador de frames nas definições avança aproximadamente 1/s durante o período apagado. Se não avançar ou não acordar, o tablet **não passou**: reportar a limitação antes de continuar o produto.
- [ ] Ajustar acender=12%, manter=3%; movimento fraco mantém ligado mas não deve acordar quando apagado. Testar em luminosidades reais (TV/lâmpadas podem causar falsos positivos).
- [ ] Alterar tempo para 5s, testar e repor 30s. Toque/despertar manual também inicia novo prazo.
- [ ] Parar deteção liberta câmara/locks; outra app consegue usar a câmara. Revogar administrador impede continuação.
- [ ] Reiniciar: verificar comportamento API 26–34 ou notificação/retoma manual em API 35+, sem prometer autostart irrestrito.
- [ ] Recusar/revogar câmara e notificações: sem crash; conceder e voltar a iniciar. Forçar paragem e reabrir.
- [ ] Com MQTT: descoberta única em dois tablets, ON/OFF, estado real do ecrã, motion, offline ao parar; broker desligado/religado e arranque sem rede.
- [ ] Android 17+: recusar rede local impede MQTT sem impedir deteção local; conceder e voltar a guardar.
- [ ] TLS: certificado válido liga; certificado errado/nome errado não liga. Sem TLS só após decisão consciente.
- [ ] Comando retido OFF não bloqueia o tablet ao reconectar. Comando inválido não faz nada.
- [ ] Teste 24h alimentado: verificar calor, consumo, estabilidade da câmara e limitações de bateria do fabricante.

## Compilar e testar

JDK 17, SDK Android 37.0 (Android 17), Build Tools 37.0.0. Gradle 9.4.1 (checksum fixo), AGP 9.2.0, Kotlin integrado no AGP; versões sem intervalos dinâmicos.

```sh
./gradlew --no-daemon assembleDebug testDebugUnitTest lintDebug
./gradlew :app:dependencyInventory
```

CI executa build, testes JVM do detetor/máquina de estados e lint em cada PR/main. Não contém testes instrumentados nem simula a câmara/políticas do fabricante. O teste físico acima é distinto dos testes automáticos.

## Releases e assinatura

A tag `v*` em `main` executa novamente build/testes/lint e publica uma **pré-release** com APK **debug-signed** e SHA-256. Não foram criados segredos nem uma chave privada de distribuição. Esta versão é para validação, não produção.

**Importante:** a chave debug do runner é efémera e muda entre execuções; um futuro APK pode não instalar por cima deste. Nesse caso é preciso remover/reinstalar (perdendo definições/identidade MQTT, e o modo dono pode obrigar a repor o tablet). Antes de distribuição regular, definir uma chave estável de release e o respetivo processo seguro, com autorização. Não usar esta assinatura para uma frota em produção.

## Segurança

Credenciais e definições ficam em `EncryptedSharedPreferences` com chave do Android Keystore. Backup Android desligado, palavra-passe sem autofill/estado de formulário e ecrã de definições protegido contra screenshots. Sem analytics, logs de credenciais, imagens em disco, permissões de armazenamento, microfone, localização ou servidor HTTP.

Componentes exportados: apenas launcher (não aplica extras) e admin protegido por `BIND_DEVICE_ADMIN`; serviço/boot privados e PendingIntents imutáveis. TLS com validação normal; modo sem TLS explicitamente avisado. Permissões GitHub mínimas, ações fixadas por SHA e sem secrets nos builds de PR. Consulte [revisão de segurança](docs/SECURITY_REVIEW.md), [plano](docs/PLAN.md) e [QA](docs/QA.md). A biblioteca `security-crypto` está descontinuada pelo AndroidX, mas é usada aqui por requisito; migrar para armazenamento Keystore direto numa versão futura.
