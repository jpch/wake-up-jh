# Wake-up JH

Protótipo Android (Kotlin), **v0.1.3**, para um tablet dedicado. A câmara frontal deteta movimento localmente e controla o ecrã sem substituir a aplicação aberta (por exemplo, Home Assistant). Repositório privado; o APK descarrega-se diretamente nas [releases](https://github.com/jpch/wake-up-jh/releases).

> **Primeiro validar no tablet.** Não foi testado num dispositivo físico. Alguns fabricantes suspendem a câmara com o ecrã realmente apagado. Ser dono do dispositivo não elimina essa limitação. A v0.1.3 é uma release normal marcada como latest, mas a compatibilidade física continua por validar; não é uma garantia de funcionamento em todos os tablets.

## O que faz

- Serviço em primeiro plano com notificação persistente e indicação de câmara do Android; não é um serviço escondido ao sistema.
- CameraX, resolução preferida 320×240 (o hardware pode escolher outra), grelha 32×24 de luminância; análise de cerca de 1 frame/s. A câmara pode captar mais frames, mas estes são descartados sem análise.
- Dois limiares configuráveis: **acender** (12% de células alteradas, por omissão) e **manter ligado** (3%). Um valor menor significa maior sensibilidade. Diferença mínima de luminância por célula: 20/255.
- Acende com movimento forte; enquanto ligado, movimento menor renova o tempo. Apaga após **30 segundos** sem movimento relevante (ajustável entre 5 e 3600 segundos).
- **Apagar o ecrã ≠ bloquear:** em modo dono e com «Desativar ecrã de bloqueio» ligada, a app desativa o keyguard enquanto funciona. Ao acordar, vê-se exatamente a aplicação que já estava em primeiro plano, sem Deslizar/PIN. Na deteção e no despertar, a app nunca lança/reabre/traz à frente Home Assistant ou outra aplicação e não reordena tarefas. Só os botões manuais de configuração descritos abaixo abrem ecrãs oficiais Android.
- Não modifica definições de brilho: mantém o brilho automático/nativo. Não grava imagens nem transmite imagens, áudio, vídeo ou dados de rostos. Alterações globais de luz podem contar como movimento; não existe deteção de pessoas.
- Ícone abre definições sem PIN. Botão **Parar já** liberta a câmara e os wake locks.
- MQTT/Home Assistant **opcional e desligado de origem**. Funciona sem HA, sem broker e sem Internet.
- Nome configurável por tablet. UUID estável por instalação evita colisões mesmo com nomes iguais; mudar o nome não cria entidades duplicadas. Desinstalar/apagar dados cria uma nova identidade.

Não inclui browser, bloqueio de quiosque, PIN de manutenção, reconhecimento facial, controlo de bateria, exportação de definições, ajuste de luminosidade ou recuperação/relançamento da aplicação de fundo.

## Instalar e configurar (recomendado: dono do dispositivo)

**Aviso: a reposição de fábrica apaga os dados do tablet.** Faça cópias e execute estes passos manualmente apenas num tablet dedicado.

1. Repor o tablet de fábrica. Concluir a configuração sem adicionar contas Google/outras contas ou perfis de trabalho. Ativar opções de programador e depuração USB e ligar a um computador com `adb`.
2. Descarregar `wake-up-jh-v0.1.3.apk` da release privada, com sessão iniciada no GitHub. Instalar (ou abrir o APK no tablet, permitindo instalação dessa origem):

   ```sh
   adb install wake-up-jh-v0.1.3.apk
   adb shell dpm set-device-owner app.wakeupjh/.AdminReceiver
   ```

   O comando tem de terminar com sucesso. Se falhar, verificar contas/perfis existentes e requisitos do fabricante; poderá ser necessária nova reposição. A app **não** repõe nem assume o dispositivo automaticamente.
3. Abrir **Wake-up JH**, conceder **Câmara** e **Notificações**. Verificar que o estado indica `Acesso ao dispositivo: Dono`. O dono já tem a função de administrador; não é necessário abrir definições de administrador nesse caso.
4. Deixar **Desativar ecrã de bloqueio** ligada (por omissão no modo dono), ativar deteção, ajustar tempo/sensibilidades, dar um nome ao tablet e premir **Guardar e aplicar**. Começa desativada por segurança. Aceder às definições do tablet para permitir execução sem restrições de bateria se o fabricante o exigir.
5. Abrir Home Assistant (ou qualquer outra app). O serviço não lança nem fecha essa app. O Home Assistant não é obrigatório.
6. Validar o checklist abaixo antes de deixar o tablet sem supervisão. **Não configurar PIN/padrão/password.** A app não os remove: se existirem, o Android recusa a desativação e a app não chama `lockNow()` nem continua a deteção. Em modo dono, a opção gere o keyguard; no fallback sem dono, selecionar manualmente bloqueio **Nenhum** nas definições Android.

### Botão de ativação e definições restritas

No topo das definições, **Acesso ao dispositivo** mostra **Dono**, **Administrador** ou **Inativo**, consultado novamente ao regressar à app. O botão **Ativar administrador do dispositivo** só aparece quando Inativo. É sempre um clique explícito: abre `ACTION_ADD_DEVICE_ADMIN` com o nosso receiver e uma explicação PT-PT; aceitar/cancelar fica a cargo do Android/utilizador. Não concede Device Owner nem ativa a deteção sozinho. Depois de confirmar, permitir a câmara, ativar a deteção e usar **Guardar e aplicar**.

**Continua a ser necessário mesmo sem bloquear? Sim:** para usar `DevicePolicyManager.lockNow()` como mecanismo de apagar o ecrã, o Android exige autorização de administrador ativo com a política `force-lock`. Isso não altera a intenção da app: com keyguard desativado/Android «Nenhum», a API suspende o ecrã em vez de exigir desbloqueio. Sem essa permissão, a app não tem uma API pública equivalente para apagar imediatamente o ecrã. Ser apenas administrador também não dá a capacidade de gerir keyguard reservada a Device Owner.

Em Android 13+, uma instalação por APK pode ser limitada por **Definições restritas**, dependendo da versão/fabricante/origem de instalação. Perto do botão aparece a indicação:

> Se o Android negar: Definições > Apps > Wake-up JH > ⋮ > Permitir definições restritas

O botão **Abrir definições da app** leva diretamente à ficha Android de Wake-up JH (`ACTION_APPLICATION_DETAILS_SETTINGS`). O utilizador decide manualmente se permite essa opção e, depois, regressa à app para voltar a tocar em **Ativar administrador do dispositivo**. A opção ⋮ pode variar/não existir no fabricante; a app não contorna nem altera automaticamente estas restrições. Os atalhos resolvem apenas ecrãs de sistema, não apps de terceiros.

**Exceção estritamente manual ao contrato de não abrir atividades:** estes dois botões podem abrir os ecrãs Android de configuração quando tocados. Movimento, arranque, MQTT e despertar nunca os invocam e continuam sem trazer nenhuma aplicação/tarefa para a frente.

### Alternativa: apenas administrador do dispositivo

Sem repor de fábrica, abrir as definições Wake-up JH e tocar em **Ativar administrador do dispositivo**. O Android abre o pedido oficial, onde se pode aceitar ou cancelar. Ao voltar, o estado deve ser **Administrador** e o botão desaparece. Alternativa manual: **Definições Android → Segurança → Apps de administração do dispositivo** (o caminho depende do fabricante). Escolher bloqueio do ecrã **Nenhum**, sem PIN/padrão/password. Permite `DevicePolicyManager.lockNow()` como suspensão num dispositivo sem tipo de bloqueio, mas não dá as isenções de dono. `requestDismissKeyguard()` é apenas fallback para uma Activity própria já visível: nunca se abre uma Activity auxiliar para isso. Se o Home Assistant/outra app estiver à frente, a app não muda de tarefa e depende da configuração Android «Nenhum». Não há garantia equivalente a Device Owner no modo administrador; validar no tablet. O arranque em segundo plano e o acesso à câmara podem ter mais restrições. Não existe root, Accessibility Service ou contorno de PIN/políticas do sistema.

Para remover: parar a deteção; em modo administrador, desativar a app nas definições de administradores do Android e desinstalar. Em modo dono pode ser necessária reposição de fábrica. Não há gestão remota nem função de limpeza do dispositivo nesta app.

## Apagar o ecrã sem keyguard

**Desativar ecrã de bloqueio** vem ligada por omissão quando Wake-up JH é dona do dispositivo. Ao ativar/arrancar, a app chama `DevicePolicyManager.setKeyguardDisabled(admin, true)` e confirma o resultado. Antes de apagar verifica novamente que não há credenciais seguras e que a política é válida. Só depois chama `lockNow()`; apesar do nome da API, sem tipo de bloqueio esta apenas suspende o dispositivo/apaga o ecrã, não o bloqueia. No despertar, reaplica/verifica a política; não envia intents de abertura de aplicações, não usa `startActivity` no despertar, não muda a tarefa e não apresenta uma Activity de wake.

Ao **Parar já**, desativar deteção ou desligar a opção e guardar, chama `setKeyguardDisabled(admin, false)` se a app tinha aplicado a alteração. Não cria PIN/password nem restaura credenciais removidas — a app nunca as removeu. Desativar esta opção deixa o keyguard a cargo do Android; para manter o contrato sem bloqueio fora do modo gerido, configurar manualmente «Nenhum».

Se existir PIN/padrão/password, ou se o Android recusar a política, a app para a função e mostra aviso em vez de chamar `lockNow()`. Não força desbloqueio seguro, não faz reset de credenciais e não altera a barra de estado. O fallback `requestDismissKeyguard()` só trata keyguard não seguro numa Activity própria que já esteja visível; nunca abre outra Activity nem força qualquer app para a frente. Tocar na notificação/ícone abre definições apenas por ação explícita do utilizador; os botões manuais de ativação/ficha da app são as únicas aberturas de ecrãs Android de configuração.

A política Device Owner é persistente no Android. Se o processo for morto/*force-stopped* sem `onDestroy`, a reposição imediata não é garantida; o registo cifrado permite voltar a abrir a app e usar **Parar já** para a repor. Num arranque/abertura com deteção desligada, tenta também repor uma alteração pendente. Se a autoridade de dono for revogada e a reposição falhar, mantém o registo e avisa, sem fingir sucesso. Usar num tablet dedicado com acesso físico controlado: não ter keyguard reduz a proteção física por decisão do utilizador.

## Reinício e limites Android

- API 26–34: o receiver `BOOT_COMPLETED` tenta retomar a deteção quando previamente ativada e autorizada. Restrições de permissões *while-in-use* / fabricante podem impedir a câmara; nesse caso abre-se manualmente a app e prime-se **Guardar e aplicar**.
- **Android 15+ (API 35+)**: o Android restringe serviços `camera` iniciados por `BOOT_COMPLETED`. A app publica uma notificação para retomar manualmente; **não promete arranque da câmara sem intervenção** nem contorna a restrição. Abrir a notificação e guardar/iniciar. Atualizações do APK seguem o mesmo caminho conservador.
- Se notificações forem recusadas, pode não aparecer o pedido de retoma: abrir pelo ícone. Um *force stop* pelo Android impede arranque por boot até voltar a abrir a app.
- O serviço usa `foregroundServiceType="camera"`, permissão `FOREGROUND_SERVICE_CAMERA`, `CAMERA` em runtime e `POST_NOTIFICATIONS` em Android 13+. Só começa a partir de uma ação visível ou de um contexto que o SO permita.
- O despertar usa um wake lock de ecrã (API legada ainda disponível; compatibilidade física a validar), com a permissão `TURN_SCREEN_ON`; não abre atividades sobre a app anterior. Apagar usa `lockNow()` apenas após a política sem credenciais/keyguard; requer administrador ativo. Em modo dono, `setKeyguardDisabled` evita que se transforme em bloqueio.
- Um wake lock parcial mantém a análise enquanto o ecrã está apagado. **Poupa o ecrã, não garante poupar bateria**: câmara/CPU consomem energia e podem aquecer. Destina-se a um tablet alimentado e com o limite de carga do próprio fabricante.

Referências: [tipos FGS](https://developer.android.com/develop/background-work/services/fgs/service-types), [restrições Android 15](https://developer.android.com/about/versions/15/behavior-changes-15), [restrições de arranque](https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start).

## Home Assistant opcional (MQTT Discovery)

1. Ter um broker e a integração MQTT do HA configurados. A app não instala nem altera o HA/broker.
2. Em Android 17+, conceder **Acesso à rede local / Dispositivos nas proximidades** quando pedido (só para MQTT; a deteção local não precisa). Ativar MQTT, indicar DNS/IPv4 (sem `mqtt://`), porta, utilizador e palavra-passe; guardar. TLS vem **ligado** e valida cadeia e nome do servidor. Usar um certificado confiável pelo sistema, por exemplo de uma CA pública; certificados autoassinados não são aceites automaticamente. Não existe botão de ignorar certificados.
3. Discovery publica `binary_sensor` de movimento e `switch` do ecrã em `homeassistant/...`. Availability/LWT retido usa `online`/`offline`. O sensor volta a OFF cerca de 2 segundos após o último frame com movimento (independente dos 30 segundos de ecrã).
4. Tópicos de estado/comando: `wakeupjh/<UUID>/motion/state`, `screen/state`, `screen/set`, `availability`. Comandos exatos `ON` ou `OFF`, não retidos. Comandos retidos ou demasiado longos são ignorados. A app volta a publicar discovery/estado ao reconectar.
5. `ON` acende e inicia o temporizador normal. `OFF` apaga, mas **não desativa a deteção**: o próximo movimento forte pode voltar a acender. Para desligar permanentemente, desativar deteção na app.
6. Dar a cada tablet credenciais próprias e ACL: publicar apenas nos seus tópicos de estado/discovery e subscrever apenas o respetivo `screen/set`; o utilizador HA publica nesse comando e lê estados. Quem controlar esse tópico pode acordar/apagar o ecrã do tablet. Broker em falta não interfere com a deteção local.

Desligar TLS é uma opção explícita para LAN de confiança (habitualmente porta 1883). TCP MQTT usa sockets Java e não fica bloqueado pela política HTTP `usesCleartextTraffic=false`: nesse modo credenciais/estado/comandos circulam sem cifra. Não usar em redes públicas. Ao desativar MQTT, o cliente anterior desliga e anuncia offline; entidades discovery retidas podem permanecer indisponíveis até remoção manual no HA/broker. Não se transmite o nome/password fora do broker escolhido. IPv6 e gestão de certificados privados não fazem parte deste protótipo.

## Checklist de validação no tablet — gate de compatibilidade

Registar modelo e versão Android privadamente; não publicar identificadores pessoais.

- [ ] Sem administrador: estado Inativo e botão destacado; cancelar ativação mantém Inativo. Aceitar muda para Administrador, oculta botão e mostra aviso Nenhum. Revogar no Android e regressar volta a Inativo.
- [ ] Device Owner: estado Dono, sem botão de ativação.
- [ ] Android 13+ com APK: se houver Definições restritas, testar Abrir definições da app → ⋮ → Permitir definições restritas manualmente; regressar e ativar administrador. Não deve abrir nenhum desses ecrãs sem clique.
- [ ] Com HA/MQTT desligado, iniciar, voltar à app de painel e verificar notificação/indicador de câmara.
- [ ] Sem movimento: o ecrã apaga ao fim de 30s; sem flash de outra atividade nem alteração de brilho.
- [ ] No modo dono, com a opção ligada, partir de bloqueio Android Deslizar (sem PIN): ativar, apagar e acordar; não deve aparecer Deslizar/keyguard.
- [ ] Deixar à frente uma app diferente do HA, anotar a tarefa em primeiro plano (ou observá-la por ADB) e repetir ciclos: deve ser a mesma, sem Activity auxiliar.
- [ ] Parar/desativar deteção e verificar reposição do keyguard; reativar volta a removê-lo. Desligar a opção e guardar também repõe.
- [ ] Configurar PIN temporário manualmente: a app deve recusar a função/não chamar lockNow, sem remover o PIN nem mostrar um pedido automático de credenciais. Retirar manualmente para continuar.
- [ ] Modo administrador sem dono: configurar Nenhum; testar sem outra Activity trazida à frente.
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
- [ ] Comando retido OFF não apaga o ecrã ao reconectar. Comando inválido não faz nada.
- [ ] Teste 24h alimentado: verificar calor, consumo, estabilidade da câmara e limitações de bateria do fabricante.

## Compilar e testar

JDK 17 e Python 3, SDK Android 37.0 (Android 17), Build Tools 37.0.0. Gradle 9.4.1 (checksum fixo), AGP 9.2.0, Kotlin integrado no AGP; versões sem intervalos dinâmicos.

```sh
python3 -m unittest discover -s scripts/tests -v
./gradlew --no-daemon assembleDebug testDebugUnitTest lintDebug
./gradlew :app:dependencyInventory
```

CI executa também os testes Python de isolamento/limpeza/verificação de assinatura. CI executa build, testes JVM do detetor/máquina de estados e lint em cada PR/main. Não contém testes instrumentados nem simula a câmara/políticas do fabricante. O teste físico acima é distinto dos testes automáticos.

## Releases e assinatura

A tag estável `vX.Y.Z` tem de apontar para um commit em `main`. O workflow volta a executar testes/lint e compila uma **release não depurável, assinada com chave fixa**, publicada como **release normal/latest**. Não existe fallback para assinatura debug: faltarem segredos ou não corresponder o certificado faz falhar a publicação. A v0.1.3 inclui `wake-up-jh-v0.1.3.apk` e `wake-up-jh-v0.1.3.apk.sha256`.

**Migração única das versões v0.1.0–v0.1.2:** é necessário **desinstalar a versão debug** antes de instalar v0.1.3, porque o Android recusa atualizar entre certificados diferentes. Isto apaga definições/identidade MQTT; anotar a configuração privadamente e parar a deteção primeiro. Em modo Administrador, revogar a administração antes de remover. Em modo Dono, a remoção pode exigir **reposição de fábrica** (apaga o tablet); não tentar contornar políticas. Depois instalar/provisionar de novo pelos passos acima. **As versões seguintes assinadas com esta mesma chave instalam por cima**, mantendo dados, desde que o `versionCode` aumente; por ADB usar `adb install -r wake-up-jh-vX.Y.Z.apk`.

Certificado público fixo: RSA 4096, CN genérico `Wake Up JH`, validade de 40 anos a partir da geração. Impressão digital **SHA-256 do certificado** (não é o checksum do APK):

```text
C8:B2:6A:FA:E9:07:6C:99:CF:F9:05:28:F0:51:E8:8C:81:6D:7F:3E:AB:7D:71:42:2A:59:B4:8E:1E:7B:30:18
```

O valor legível por ferramentas está em [`signing/release-cert-sha256.txt`](signing/release-cert-sha256.txt). Antes de publicar, `apksigner verify --print-certs` tem de verificar a assinatura e corresponder exatamente a este certificado; `aapt` confirma que não é depurável, que o pacote é `app.wakeupjh` e que a versão corresponde à tag.

Os quatro Actions secrets autorizados (`SIGNING_KEYSTORE_B64`, `SIGNING_STORE_PASSWORD`, `SIGNING_KEY_ALIAS`, `SIGNING_KEY_PASSWORD`) só são disponibilizados ao passo de assinatura de tags no repositório original. PRs, incluindo forks, compilam debug **sem segredos**; builds locais sem variáveis de assinatura podem gerar release **não assinada**, nunca publicável por este workflow. A chave é materializada num diretório temporário privado (700/600), removido no fim inclusive se Gradle falhar. A compilação assinada usa `--offline`, sem daemon nem caches de configuração/build, e com histórico Gradle num diretório temporário privado; a preparação/testes/lint anteriores não recebem a chave. Nenhuma password é argumento da linha de comandos ou conteúdo do APK/repositório. Existe cópia de recuperação cifrada fora do repositório; proteger também o acesso ao computador e aos administradores GitHub. Nunca substituir/regenerar a chave sem um plano de migração aprovado.

Verificar o checksum do ficheiro descarregado:

```sh
sha256sum -c wake-up-jh-v0.1.3.apk.sha256
```

A assinatura estável não elimina a necessidade de validação física do tablet, nem as limitações da câmara com o ecrã apagado.

## Segurança

Credenciais e definições ficam em `EncryptedSharedPreferences` com chave do Android Keystore. Backup Android desligado, palavra-passe sem autofill/estado de formulário e ecrã de definições protegido contra screenshots. Sem analytics, logs de credenciais, imagens em disco, permissões de armazenamento, microfone, localização ou servidor HTTP.

Componentes exportados: apenas launcher (não aplica extras) e admin protegido por `BIND_DEVICE_ADMIN`; serviço/boot privados e PendingIntents imutáveis. TLS com validação normal; modo sem TLS explicitamente avisado. Permissões GitHub mínimas, ações fixadas por SHA e sem secrets nos builds de PR. Consulte [QA/revisão e segurança v0.1.3](docs/QA-SECURITY-0.1.3.md) e [plano v0.1.3](docs/PLAN-0.1.3.md). A biblioteca `security-crypto` está descontinuada pelo AndroidX, mas é usada aqui por requisito; migrar para armazenamento Keystore direto numa versão futura.
