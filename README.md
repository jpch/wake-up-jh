# Motion Wake

**v0.1.5** — controlo visual do ecrã por movimento, sem substituir a aplicação aberta. Sem movimento, o ecrã pode ficar preto (predefinição) ou mesmo desligado. APK nas [releases](https://github.com/jpch/wake-up-jh/releases).

> **Protótipo: validar no tablet.** Não foram executados testes físicos nem instrumentados nesta versão. Ecrã preto não é suspensão real: ecrã, CPU e câmara continuam ligados, com consumo e calor. Mesmo em AMOLED, não significa que o dispositivo esteja inteiramente desligado.

## Funcionamento

- Serviço em primeiro plano com notificação persistente e indicador de câmara Android. Análise local CameraX, resolução preferida 320×240, grelha de luminância 32×24, cerca de 1 análise/s. Não grava nem transmite imagens, áudio ou rostos.
- Opção **Repouso sem movimento**: **Ecrã preto** (predefinição) ou **Ecrã desligado**. O ecrã desligado é para tablets com bloqueio em Nenhum: encurta o tempo até o ecrã apagar nas definições do sistema para 1 s enquanto está em repouso, liberta o lock de ecrã, mantém CPU e câmara, e restaura o tempo original ao acordar. Exige **Modificar definições do sistema**. Não usa administrador, `lockNow` nem acessibilidade. Se o bloqueio for seguro, a app recusa ativar este modo e não o contorna.
- Após **30 segundos** sem movimento (5–3600 configuráveis), no modo preto coloca uma janela **preta opaca** sobre a aplicação aberta. O brilho dessa janela fica no mínimo (`screenBrightness=0`), **sem escrever nas definições globais**. Ao retirar a janela, regressa o brilho nativo/automático ou a preferência da aplicação à frente.
- Movimento forte (12% por omissão) retira o preto; movimento mais fraco (3%) renova o prazo enquanto visível. Menor percentagem = maior sensibilidade. Mudanças globais de luz também contam; não reconhece pessoas.
- **Um toque só acorda:** o fluxo de toque é consumido até levantar o dedo, sem clicar na app por baixo. Movimento/MQTT durante esse toque adiam a remoção até ao fim do gesto.
- Nunca abre, relança ou traz outra aplicação/tarefa para a frente. A app que estava aberta permanece lá. Só os botões manuais de permissões e o toque na notificação abrem ecrãs.
- No modo preto, enquanto o serviço corre, um wake lock de ecrã mantém-no ligado **independentemente da app à frente, do movimento ou do estado preto**. No modo ecrã desligado, esse lock só é mantido enquanto o ecrã deve estar aceso. Um lock parcial mantém CPU/câmara; ambos são limitados a 10 minutos e renovados a cada 5 minutos. `Parar já`, desativar ou terminar o processo liberta-os e remove a janela: o Android regressa ao comportamento normal.
- A app **não bloqueia nem desbloqueia**. Pode manter o seu PIN. Botão físico de energia, políticas de segurança, força de paragem, restrições de bateria ou falha/morte do serviço continuam a poder apagar/bloquear o tablet. Nenhuma garantia contorna o Android.
- Se outra app usar a câmara, a deteção aguarda a disponibilidade e tenta retomar automaticamente (CameraX; falhas de associação têm nova tentativa). Durante a pausa conhecida, retira o preto e mantém o ecrã ligado. Não monopoliza nem força prioridade sobre uma videochamada. Compatibilidade a validar no tablet.
- Nome por tablet, identidade UUID estável, MQTT opcional e desligado de origem. Funciona sem HA/broker/Internet.

### Limite importante: barras e zonas protegidas

A janela pede a área inteira (`MATCH_PARENT`, layout sem limites e recortes incluídos), **mas `TYPE_APPLICATION_OVERLAY` fica abaixo das janelas críticas do Android**. Não é possível garantir que tape barras de estado/navegação, teclado, notificações ou indicadores de privacidade em todos os dispositivos; o sistema e outras apps podem ocultar sobreposições. Se a app de painel já usar modo imersivo, o resultado pode parecer totalmente preto. O Motion Wake não força esse modo noutra app e não promete ocultar as barras: fazê-lo universalmente exigiria outra arquitetura/permissões que não foram adicionadas.

Referências: [WindowManager.LayoutParams](https://developer.android.com/reference/android/view/WindowManager.LayoutParams#TYPE_APPLICATION_OVERLAY), [PowerManager](https://developer.android.com/reference/android/os/PowerManager#SCREEN_BRIGHT_WAKE_LOCK). O lock de ecrã é uma API legada ainda disponível; não depende do `FLAG_KEEP_SCREEN_ON` de uma Activity em segundo plano. O brilho mínimo real e o efeito do override da janela dependem do dispositivo. Num LCD pode continuar a notar-se luz.

## Instalar / atualizar

1. Parar a deteção. Instalar **por cima**, sem desinstalar nem apagar dados: `adb install -r wake-up-jh-v0.1.5.apk`, ou abrir o APK no tablet / atualizar pelo Obtainium quando a release v0.1.5 existir. A chave fixa e o pacote mantêm-se; `versionCode=6`.
2. Abrir Motion Wake. A migração restaura primeiro o keyguard se a app era dona; só depois retira o papel de dona e o administrador antigo. Se a remoção for assíncrona/falhar, fica pendente e repete ao abrir; não inicia a deteção até confirmar. Não configura PIN nem apaga dados.
3. Premir **Permitir Mostrar sobre outras apps** e autorizar no Android. O estado atualiza ao regressar. Android 13+: se existir bloqueio por definições restritas, ir a Apps > Motion Wake > ⋮ > Permitir definições restritas; o atalho **Abrir definições da app** ajuda, mas a opção varia.
4. Conceder **Câmara** e **Notificações**. Usar **Bateria: configurar Sem restrições**: abre a ficha Android; escolher Bateria > Sem restrições, se disponível. Não concede isenções automaticamente.
5. Os botões de permissões estão juntos no topo. Para **Ecrã desligado**, premir também **Permitir modificar definições do sistema** e ter o bloqueio do tablet em Nenhum.
6. Ativar deteção, escolher o repouso, ajustar nome/tempo/sensibilidades e **Guardar e aplicar**. Voltar à aplicação que quer mostrar. Testar pelo menos 20 ciclos.

**Não existe ativação de administrador/dono nesta versão.** O antigo `AdminReceiver` fica apenas como componente de compatibilidade, sem políticas `force-lock`, para remover autoridade após atualizar; é desativado no PackageManager depois de confirmada a remoção, desaparecendo das opções de administração. Antes disso, uma nova ativação manual é imediatamente retirada. Não existe `lockNow`, bypass de PIN, Accessibility Service, root ou escrita de brilho global.

## Reinício e limites Android

API 26–34 tenta retomar se já estava ativada e as permissões existem; o fabricante pode exigir início manual. Em **Android 15+**, as restrições de serviços de câmara iniciados após boot exigem retoma visível: notificação para abrir a app e guardar/iniciar. Se notificações forem recusadas, abrir pelo ícone. Force stop impede autostart até abrir novamente. Revogar sobreposição para o serviço e liberta os locks. Não há quiosque seguro/PIN de manutenção: o sistema continua acessível.

## Home Assistant / MQTT opcional

- Ativar MQTT e indicar host DNS/IPv4 sem esquema, porta e credenciais. Em Android 17+, permitir rede local quando pedido. TLS ligado por omissão, cadeia e hostname verificados; sem opção de ignorar certificados. Certificados autoassinados precisam de infraestrutura confiável fora desta app.
- HA discovery: `binary_sensor` movimento e `switch` Ecrã; UUID por instalação, nome livre sem duplicar entidades. `screen/set` aceita apenas `ON`/`OFF` exatos, não retidos e de tamanho limitado. `ON` retira o preto e inicia prazo; `OFF` mostra preto sem desligar deteção. Movimento forte/toque voltam a acordar.
- Estado `screen/state`: ON = sem preto e dispositivo interativo; OFF = preto ou ecrã fisicamente apagado. Reflete a janela da app, não certifica visibilidade de janelas protegidas Android. Tópicos: `motionwake/<UUID>/motion/state`, `screen/state`, `screen/set`, `availability`; discovery em `homeassistant/...`; LWT online/offline. Reconexão volta a publicar estado. Com o bloqueio seguro/power-button ativo, comandos não o ultrapassam.
- Sem TLS é uma escolha explícita apenas para LAN confiável: credenciais e comandos circulam sem cifra. Usar credencial/ACL por tablet, restrita aos seus tópicos. Quem publicar comandos pode tapar/destapar visualmente o painel, nunca desbloquear PIN. Sem rede/broker, a deteção local mantém-se. Desativar MQTT anuncia offline; discovery retido pode precisar de remoção manual.

## Checklist físico — ainda por executar

- [ ] Atualizar da v0.1.3 preserva definições/identidade; autoridade antiga desaparece e keyguard/PIN normal mantém-se.
- [ ] Autorizar/recusar/revogar sobreposição e câmara não provoca crash nem loops; parar repõe brilho e timeout nativos.
- [ ] Com outra app à frente e timeout Android curto, aguardar >5 minutos sem movimento: permanece interativo, sem bloqueio; o preto não altera a tarefa aberta.
- [ ] Preto mínimo, recortes e orientação: registar as barras/indicadores que o Android mantém visíveis. Confirmar luminosidade LCD/AMOLED real.
- [ ] Toque longo, arrasto e múltiplos dedos: o primeiro gesto apenas retira o preto, sem acionar botões por baixo; movimento/MQTT durante o gesto também não deixam passar cliques.
- [ ] Movimento retira preto; dois limiares e prazo funcionam. Auto brilho/preferência anterior regressa.
- [ ] Abrir videochamada/câmara noutra app, verificar pausa e retoma; botão físico e PIN continuam protegidos.
- [ ] MQTT discovery, ON/OFF, reconexão, comandos inválidos/retidos, TLS válido/inválido, broker em falta, offline ao parar.
- [ ] Reinício, force stop, restrições do fabricante e ensaio alimentado 24h: consumo/calor/estabilidade.

## Compilar e testar

JDK 17, Python 3, SDK Android 37.0 / Build Tools 37.0.0, Gradle 9.4.1, AGP 9.2.0; versões fixas.

```sh
python3 -m unittest discover -s scripts/tests -v
./gradlew --no-daemon --no-configuration-cache assembleDebug testDebugUnitTest lintDebug assembleRelease lintRelease
./gradlew :app:dependencyInventory
python3 scripts/audit_dependencies.py
```

Testes JVM: detetor, máquina de estados **visuais**, renovação/libertação dos locks e ordem/falhas/idempotência da migração. Testes de contrato verificam ausência de lançamentos automáticos, APIs de bloqueio e permissões perigosas desnecessárias. São testes de lógica/contrato, **não comprovam comportamento WindowManager/CameraX num tablet**.

## Releases e assinatura

A tag estável `vX.Y.Z` tem de apontar para um commit em `main`. O workflow volta a executar testes/lint e compila uma **release não depurável, assinada com chave fixa**, publicada como **release normal/latest**. Não existe fallback para assinatura debug: faltarem segredos ou não corresponder o certificado faz falhar a publicação. A v0.1.4 inclui `wake-up-jh-v0.1.4.apk` e `wake-up-jh-v0.1.4.apk.sha256`.

**Migração única das versões v0.1.0–v0.1.2:** é necessário **desinstalar a versão debug** antes de instalar uma versão com chave fixa, porque o Android recusa atualizar entre certificados diferentes. Isto apaga definições/identidade MQTT; anotar a configuração privadamente e parar a deteção primeiro. Em modo Administrador, revogar a administração antes de remover. Em modo Dono, a remoção pode exigir **reposição de fábrica** (apaga o tablet); não tentar contornar políticas. Depois instalar e abrir a app pelos passos acima. **As versões seguintes assinadas com esta mesma chave instalam por cima**, mantendo dados, desde que o `versionCode` aumente; por ADB usar `adb install -r wake-up-jh-vX.Y.Z.apk`.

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

Credenciais em EncryptedSharedPreferences/Android Keystore, backup desligado, palavra-passe sem autofill/estado e definições com FLAG_SECURE e filtro de toques obscurecidos. Sem analytics, servidor HTTP, imagem em disco ou logs de credenciais.

Sobreposição opaca, não focável, sem recolha de texto nem encaminhamento de input; sai com toque, movimento, MQTT ou paragem. Não desenha interfaces de consentimento, não oculta indicadores de sistema nem pede para contornar janelas protegidas. Expor o launcher não inicia o serviço por extras. Serviço/boot privados; receiver legado exportado apenas com BIND_DEVICE_ADMIN. PendingIntents imutáveis; permissões Actions mínimas e ações fixadas por SHA; secrets só no passo de assinatura da tag.

Revisão, limitações e resultados em [QA e segurança v0.1.4](docs/QA-SECURITY-0.1.4.md). A biblioteca security-crypto está descontinuada pelo AndroidX; a substituição futura exige migração cuidadosa do armazenamento, não realizada nesta versão.
