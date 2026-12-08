# Motion Wake

**v0.1.8** — controlo visual do ecrã por movimento (e, opcionalmente, por som), sem substituir a aplicação aberta. Sem movimento, o ecrã pode ficar preto (predefinição) ou mesmo desligado. APK nas [releases](https://github.com/jpch/wake-up-jh/releases).

> **Protótipo: validar no tablet.** Não foram executados testes físicos nem instrumentados nesta versão. Ecrã preto não é suspensão real: ecrã, CPU e câmara continuam ligados, com consumo e calor. Mesmo em AMOLED, não significa que o dispositivo esteja inteiramente desligado.

## Funcionamento

- Serviço em primeiro plano com notificação persistente e indicador de câmara Android. Análise local CameraX (câmara **frontal** por omissão ou **traseira**; só são oferecidas as que o tablet tem), resolução preferida 320×240, grelha de luminância 32×24, cerca de 1 análise/s. Não grava imagens, áudio ou rostos; só transmite vídeo se o stream RTSP for ativado (ver abaixo).
- **Definições em lista**, ao estilo das definições de deteção de movimento do Fully Kiosk: cada linha mostra o valor atual a cinzento e abre um diálogo. Secções: **Permissões**, **Deteção por câmara**, **Deteção por som**, **Ecrã**, **Arranque** e **Stream para o Home Assistant**. As alterações aplicam-se de imediato.
- **Pré-visualização para calibrar**, só dentro das definições: imagem pequena da câmara e percentagem de movimento em tempo real. Enquanto as definições estão abertas, a deteção em segundo plano fica em pausa. Nunca aparece por cima de outras apps.
- Opção **Repouso sem movimento**: **Ecrã preto** (predefinição) ou **Ecrã desligado**. O ecrã desligado é para tablets com bloqueio em Nenhum: encurta o tempo até o ecrã apagar nas definições do sistema para 1 s enquanto está em repouso, liberta o lock de ecrã, mantém CPU e câmara, e restaura o tempo original ao acordar. Se **Mostrar sobre outras apps** estiver permitido, tapa também a app aberta com preto (sem manter o ecrã ligado), para que um vídeo ou stream de câmara ao vivo, por exemplo num dashboard do Home Assistant, deixe de impedir o ecrã de apagar. Depende do Android do tablet. Exige **Modificar definições do sistema**. Não usa administrador, `lockNow` nem acessibilidade. Se o bloqueio for seguro, a app recusa ativar este modo e não o contorna.
- Após **30 segundos** sem movimento (5–3600 configuráveis), no modo preto coloca uma janela **preta opaca** sobre a aplicação aberta. O brilho dessa janela fica no mínimo (`screenBrightness=0`), **sem escrever nas definições globais**. Ao retirar a janela, regressa o brilho nativo/automático ou a preferência da aplicação à frente.
- **Sensibilidade 0–100** (maior = mais sensível; 36 por omissão): define a percentagem de imagem alterada que retira o preto (36 → 12%) e, a um quarto disso, a que renova o prazo enquanto visível (36 → 3%). Mudanças globais de luz também contam; não reconhece pessoas.
- **Deteção por som** (desligada por omissão, sensibilidade 0–100): um som forte conta como movimento. Só o nível (dBFS) é calculado em memória; o áudio **nunca é gravado, guardado nem enviado**. Exige a permissão Microfone. Regra do Android 14+: depois de reiniciar o tablet, o microfone só funciona após abrir a app; até lá a deteção continua só com a câmara.
- **Transições suaves:** o preto aparece em 1,5 s com o brilho a descer e desaparece em 0,5 s. No modo ecrã desligado, o ecrã só apaga depois da transição e, ao acordar, acende em preto e revela a app.
- **Um toque só acorda:** o fluxo de toque é consumido até levantar o dedo, sem clicar na app por baixo. Movimento durante esse toque adiam a remoção até ao fim do gesto.
- **Só abre outra app se a escolher**, e só uma: em **Arranque > Abrir outra app depois do arranque** escolhe a app (por exemplo o Home Assistant, pacote `io.homeassistant.companion.android` ou `io.homeassistant.companion.android.minimal`) numa lista das apps com ícone no lançador, ou **Nenhuma** (predefinição). Depois de reiniciar o tablet, com **Arrancar automaticamente com o tablet** ligado e a deteção ativa, a Motion Wake arranca e traz essa app para a frente. Acontece só no arranque: não ao acender o ecrã, não ao atualizar a app. Desde o Android 10 o sistema bloqueia aberturas de apps a partir do arranque; a Motion Wake usa a permissão **Mostrar sobre outras apps**, que já é necessária para o ecrã preto (sem permissões novas). Sem ela, ou se o Android recusar, nada acontece. **Abrir agora (teste)** abre a app escolhida já. Nunca abre outra coisa: não lê intents nem extras de ninguém e nunca abre a própria Motion Wake. A app que estava aberta permanece lá. Os botões manuais de permissões e o toque na notificação também abrem ecrãs.
- **Depuração do som** nas definições: com a deteção por som ligada e o microfone autorizado, mostra o nível atual (dBFS), o limiar da sensibilidade e **ACORDARIA** quando o som o acordaria, ao vivo (também ao mexer na sensibilidade). A depuração não abre o microfone: mostra o nível do próprio serviço. **Com a deteção por som ligada, o serviço mantém o microfone sempre aberto**, também com as definições abertas; ligar/desligar o som e mudar a sensibilidade aplicam-se de imediato, sem reiniciar o serviço. Mostra «Ligue a deteção por som», «Serviço parado» ou «sem leitura» quando não há nível. O nível fica só em memória.
- **Arrancar automaticamente com o tablet** (ligado por omissão): se desligado, a Motion Wake não retoma a deteção depois de reiniciar.
- No modo preto, enquanto o serviço corre, um wake lock de ecrã mantém-no ligado **independentemente da app à frente, do movimento ou do estado preto**. No modo ecrã desligado, esse lock só é mantido enquanto o ecrã deve estar aceso. Um lock parcial mantém CPU/câmara; ambos são limitados a 10 minutos e renovados a cada 5 minutos. `Parar já`, desativar ou terminar o processo liberta-os e remove a janela: o Android regressa ao comportamento normal.
- A app **não bloqueia nem desbloqueia**. Pode manter o seu PIN. Botão físico de energia, políticas de segurança, força de paragem, restrições de bateria ou falha/morte do serviço continuam a poder apagar/bloquear o tablet. Nenhuma garantia contorna o Android.
- Se outra app usar a câmara, a deteção aguarda a disponibilidade e tenta retomar automaticamente (CameraX; falhas de associação têm nova tentativa). Durante a pausa conhecida, retira o preto e mantém o ecrã ligado. Não monopoliza nem força prioridade sobre uma videochamada. Compatibilidade a validar no tablet.
- **Stream RTSP para o Home Assistant / go2rtc** (desligado por omissão): `rtsp://utilizador:palavra-passe@TABLET_IP:8554/motionwake`, H.264 1280×720 a 15 fps codificado por hardware, da mesma câmara da deteção. Utilizador e palavra-passe obrigatórios (12 a 64 caracteres; o botão **Gerar** cria uma palavra-passe aleatória para copiar para o go2rtc; autenticação Digest); só aceita clientes da rede local (endereços privados, por Wi-Fi/hotspot/Ethernet). Quem não se autentica em 10 s é desligado e tentativas falhadas repetidas são bloqueadas temporariamente. Enquanto as definições estão abertas o stream fica em pausa (o go2rtc recebe 503 e volta a ligar-se depois). Funciona com o ecrã ligado ou desligado; a notificação indica quando está ativo e as definições mostram o endereço com a palavra-passe mascarada. Configuração em [docs/GO2RTC.md](docs/GO2RTC.md):

  ```yaml
  streams:
    tablet: rtsp://user:pass@TABLET_IP:8554/motionwake
  ```

- **Rede só para o stream:** a permissão de Internet existe apenas para o servidor RTSP, que aceita ligações e nunca liga para fora. Sem MQTT, telemetria nem envio de dados. No Android 17 é também necessária a permissão **Rede local** para aceitar clientes da LAN.

### Limite importante: barras e zonas protegidas

A janela pede a área inteira (`MATCH_PARENT`, layout sem limites e recortes incluídos), **mas `TYPE_APPLICATION_OVERLAY` fica abaixo das janelas críticas do Android**. Não é possível garantir que tape barras de estado/navegação, teclado, notificações ou indicadores de privacidade em todos os dispositivos; o sistema e outras apps podem ocultar sobreposições. Se a app de painel já usar modo imersivo, o resultado pode parecer totalmente preto. O Motion Wake não força esse modo noutra app e não promete ocultar as barras: fazê-lo universalmente exigiria outra arquitetura/permissões que não foram adicionadas.

Referências: [WindowManager.LayoutParams](https://developer.android.com/reference/android/view/WindowManager.LayoutParams#TYPE_APPLICATION_OVERLAY), [PowerManager](https://developer.android.com/reference/android/os/PowerManager#SCREEN_BRIGHT_WAKE_LOCK). O lock de ecrã é uma API legada ainda disponível; não depende do `FLAG_KEEP_SCREEN_ON` de uma Activity em segundo plano. O brilho mínimo real e o efeito do override da janela dependem do dispositivo. Num LCD pode continuar a notar-se luz.

## Instalar / atualizar

1. Parar a deteção. Instalar **por cima**, sem desinstalar nem apagar dados: `adb install -r wake-up-jh-v0.1.8.apk`, ou abrir o APK no tablet / atualizar pelo Obtainium. A chave fixa e o pacote mantêm-se; `versionCode=9`.
2. Abrir Motion Wake. A migração restaura primeiro o keyguard se a app era dona; só depois retira o papel de dona e o administrador antigo. Se a remoção for assíncrona/falhar, fica pendente e repete ao abrir; não inicia a deteção até confirmar. Não configura PIN nem apaga dados.
3. Premir **Permitir Mostrar sobre outras apps** e autorizar no Android. O estado atualiza ao regressar. Android 13+: se existir bloqueio por definições restritas, ir a Apps > Motion Wake > ⋮ > Permitir definições restritas; o atalho **Abrir definições da app** ajuda, mas a opção varia.
4. Conceder **Câmara** e **Notificações** (e **Microfone** / **Rede local** só se usar som ou stream). Usar **Bateria: configurar Sem restrições**: abre a ficha Android; escolher Bateria > Sem restrições, se disponível. Não concede isenções automaticamente.
5. Os botões de permissões estão juntos no topo. Para **Ecrã desligado**, premir também **Permitir modificar definições do sistema** e ter o bloqueio do tablet em Nenhum.
6. Ativar deteção, escolher câmara, repouso, tempo e sensibilidade (usar a pré-visualização para calibrar). Opcionalmente ativar som e stream. Voltar à aplicação que quer mostrar. Testar pelo menos 20 ciclos.

**Não existe ativação de administrador/dono nesta versão.** O antigo `AdminReceiver` fica apenas como componente de compatibilidade, sem políticas `force-lock`, para remover autoridade após atualizar; é desativado no PackageManager depois de confirmada a remoção, desaparecendo das opções de administração. Antes disso, uma nova ativação manual é imediatamente retirada. Não existe `lockNow`, bypass de PIN, Accessibility Service, root ou escrita de brilho global.

## Reinício e limites Android

Com **Mostrar sobre outras apps** permitido, depois de reiniciar (ou atualizar) a Motion Wake mostra primeiro uma pequena janela sobreposta quase invisível (24 dp, cerca de 9 % de opacidade, não tocável nem focável) e só depois tenta iniciar o serviço de deteção, incluindo o microfone se a deteção por som estiver ligada. Espera até o serviço confirmar (ou 3 s) e depois abre a app escolhida, se houver, com a mesma janela, que é sempre removida no fim. Sem essa permissão mantém-se o comportamento anterior: notificação «retomar deteção» no Android 15+. **Por confirmar num tablet:** a regra do Android 14+ para serviços de câmara/microfone iniciados em segundo plano não inclui a permissão de sobreposição nas exceções, por isso o Android pode continuar a recusar após reiniciar.

API 26–34 tenta retomar se já estava ativada e as permissões existem; o fabricante pode exigir início manual. Em **Android 15+**, as restrições de serviços de câmara iniciados após boot exigem retoma visível: notificação para abrir a app e guardar/iniciar. Se notificações forem recusadas, abrir pelo ícone. Force stop impede autostart até abrir novamente. Revogar sobreposição para o serviço e liberta os locks. Não há quiosque seguro/PIN de manutenção: o sistema continua acessível.

## Checklist físico — ainda por executar

- [ ] Atualizar da v0.1.3 preserva definições/identidade; autoridade antiga desaparece e keyguard/PIN normal mantém-se.
- [ ] Autorizar/recusar/revogar sobreposição e câmara não provoca crash nem loops; parar repõe brilho e timeout nativos.
- [ ] Com outra app à frente e timeout Android curto, aguardar >5 minutos sem movimento: permanece interativo, sem bloqueio; o preto não altera a tarefa aberta.
- [ ] Preto mínimo, recortes e orientação: registar as barras/indicadores que o Android mantém visíveis. Confirmar luminosidade LCD/AMOLED real.
- [ ] Toque longo, arrasto e múltiplos dedos: o primeiro gesto apenas retira o preto, sem acionar botões por baixo; movimento durante o gesto também não deixam passar cliques.
- [ ] Movimento retira preto; sensibilidade e prazo funcionam; definições antigas migradas para a sensibilidade equivalente. Auto brilho/preferência anterior regressa.
- [ ] Câmara traseira/frontal, pré-visualização nas definições e pausa da deteção enquanto estão abertas.
- [ ] Som forte acorda; após reiniciar, o microfone só volta depois de abrir a app.
- [ ] Stream no go2rtc com o ecrã ligado e desligado; credencial errada recusada; orientação da imagem; consumo/calor com o stream ligado.
- [ ] Abrir videochamada/câmara noutra app, verificar pausa e retoma; botão físico e PIN continuam protegidos.
- [ ] Ecrã desligado com stream de câmara ao vivo à frente: apaga após o tempo sem movimento e acende com movimento.
- [ ] Reinício, force stop, restrições do fabricante e ensaio alimentado 24h: consumo/calor/estabilidade.

## Compilar e testar

JDK 17, Python 3, SDK Android 37.0 / Build Tools 37.0.0, Gradle 9.4.1, AGP 9.2.0; versões fixas.

```sh
python3 -m unittest discover -s scripts/tests -v
./gradlew --no-daemon --no-configuration-cache assembleDebug testDebugUnitTest lintDebug assembleRelease lintRelease
./gradlew :app:dependencyInventory
python3 scripts/audit_dependencies.py
```

Testes JVM: detetor, sensibilidade e migração, máquina de estados **visuais**, renovação/libertação dos locks, ordem/falhas/idempotência da migração, nível de som, lista de endereços LAN, autenticação Digest, pedidos RTSP e empacotamento RTP H.264. Testes de contrato verificam ausência de lançamentos automáticos, APIs de bloqueio e permissões perigosas desnecessárias. São testes de lógica/contrato, **não comprovam comportamento WindowManager/CameraX num tablet**.

## Releases e assinatura

A tag estável `vX.Y.Z` tem de apontar para um commit em `main`. O workflow volta a executar testes/lint e compila uma **release não depurável, assinada com chave fixa**, publicada como **release normal/latest**. Não existe fallback para assinatura debug: faltarem segredos ou não corresponder o certificado faz falhar a publicação. A v0.1.4 inclui `wake-up-jh-v0.1.4.apk` e `wake-up-jh-v0.1.4.apk.sha256`.

**Migração única das versões v0.1.0–v0.1.2:** é necessário **desinstalar a versão debug** antes de instalar uma versão com chave fixa, porque o Android recusa atualizar entre certificados diferentes. Isto apaga as definições; anotar a configuração privadamente e parar a deteção primeiro. Em modo Administrador, revogar a administração antes de remover. Em modo Dono, a remoção pode exigir **reposição de fábrica** (apaga o tablet); não tentar contornar políticas. Depois instalar e abrir a app pelos passos acima. **As versões seguintes assinadas com esta mesma chave instalam por cima**, mantendo dados, desde que o `versionCode` aumente; por ADB usar `adb install -r wake-up-jh-vX.Y.Z.apk`.

Certificado público fixo: RSA 4096, CN genérico `Motion Wake`, validade de 40 anos a partir da geração. Impressão digital **SHA-256 do certificado** (não é o checksum do APK):

```text
C8:B2:6A:FA:E9:07:6C:99:CF:F9:05:28:F0:51:E8:8C:81:6D:7F:3E:AB:7D:71:42:2A:59:B4:8E:1E:7B:30:18
```

O valor legível por ferramentas está em [`signing/release-cert-sha256.txt`](signing/release-cert-sha256.txt). Antes de publicar, `apksigner verify --print-certs` tem de verificar a assinatura e corresponder exatamente a este certificado; `aapt` confirma que não é depurável, que o pacote é `app.wakeupjh` e que a versão corresponde à tag.

Os quatro Actions secrets autorizados (`SIGNING_KEYSTORE_B64`, `SIGNING_STORE_PASSWORD`, `SIGNING_KEY_ALIAS`, `SIGNING_KEY_PASSWORD`) só são disponibilizados ao passo de assinatura de tags no repositório original. PRs, incluindo forks, compilam debug **sem segredos**; builds locais sem variáveis de assinatura podem gerar release **não assinada**, nunca publicável por este workflow. A chave é materializada num diretório temporário privado (700/600), removido no fim inclusive se Gradle falhar. A compilação assinada usa `--offline`, sem daemon nem caches de configuração/build, e com histórico Gradle num diretório temporário privado; a preparação/testes/lint anteriores não recebem a chave. Nenhuma password é argumento da linha de comandos ou conteúdo do APK/repositório. Existe cópia de recuperação cifrada fora do repositório; proteger também o acesso ao computador e aos administradores GitHub. Nunca substituir/regenerar a chave sem um plano de migração aprovado.

Verificar o checksum do ficheiro descarregado:

```sh
sha256sum -c wake-up-jh-v0.1.4.apk.sha256
```

A assinatura estável não elimina a necessidade de validação física do tablet, nem as limitações de sobreposição/câmara de cada fabricante.

## Segurança

Credenciais do stream em EncryptedSharedPreferences/Android Keystore, backup e transferência desligados, palavra-passe mascarada, sem autofill/estado, definições e diálogos com FLAG_SECURE e filtro de toques obscurecidos. Sem analytics, servidor HTTP, imagem ou áudio em disco, nem logs de pedidos/credenciais. O servidor RTSP aceita só clientes LAN (Wi-Fi/hotspot/Ethernet, sem loopback), exige Digest em todos os métodos exceto OPTIONS, só RTP sobre TCP, limita pedidos e clientes (prazo de 10 s para autenticar, no máximo 2 ligações sem autenticação, bloqueio progressivo por endereço e global após falhas). A versão de lançamento é reduzida com R8 e verificada no fluxo de publicação (sem código de sockets cliente nem microfone do RootEncoder). O vídeo RTSP não é cifrado: usar só numa rede de confiança e nunca reencaminhar a porta 8554 para a Internet. RootEncoder (Apache-2.0) é usado apenas como codificador H.264, versão fixa e checksum verificado na compilação.

Sobreposição opaca, não focável, sem recolha de texto nem encaminhamento de input; sai com toque, movimento ou paragem. Não desenha interfaces de consentimento, não oculta indicadores de sistema nem pede para contornar janelas protegidas. Expor o launcher não inicia o serviço por extras. Serviço/boot privados; receiver legado exportado apenas com BIND_DEVICE_ADMIN. PendingIntents imutáveis; permissões Actions mínimas e ações fixadas por SHA; secrets só no passo de assinatura da tag.

Revisão, limitações e resultados em [revisão de segurança](docs/SECURITY_REVIEW.md) e [QA e segurança v0.1.4](docs/QA-SECURITY-0.1.4.md). A biblioteca security-crypto está descontinuada pelo AndroidX; a substituição futura exige migração cuidadosa do armazenamento, não realizada nesta versão.
