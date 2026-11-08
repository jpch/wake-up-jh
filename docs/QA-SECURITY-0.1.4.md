# QA, revisão de código e segurança — v0.1.4

Data: 8 novembro 2026 (Europe/Lisbon). Revisão efetuada pelo mesmo executor, não por auditor independente.

## Evidência local

- `python3 -m unittest discover -s scripts/tests -v`: **19 testes, zero falhas** (fronteira de assinatura, limpeza, certificado/versão e workflows).
- Gradle `assembleDebug testDebugUnitTest lintDebug assembleRelease lintRelease :app:dependencyInventory`: **sucesso**, 53 testes JVM, zero falhas/erros.
- Distribuição JVM: detetor 8; MQTT 5; estado visual 18; keep-on 5; migração 7; contratos de Android/foreground/overlay 10.
- Lint debug/release: zero erros; 26 avisos por variante (dependências/AGP com atualizações, KTX/recursos e UI/PT-PT/acessibilidade do touch sink). Não são testes de runtime.
- OSV querybatch: **38 dependências runtime, zero avisos de vulnerabilidade devolvidos**. Não prova ausência de vulnerabilidades futuras.
- `git diff --check`: sem erros.
- CI de PR/main e workflow de release têm de passar antes de considerar a publicação concluída; a evidência final são os runs GitHub e os assets assinados da tag.

## Critérios revistos

- `KeepOnPolicy` tem locks do serviço independentes de Activity, pontuação e estado visual. Simulação lógica de uma hora sem movimento renova ambos; preto não liberta display; parar liberta e não readquire; lock expirado é recuperado.
- `ScreenState` já não sincroniza o estado preto com `PowerManager.isInteractive`, pois o ecrã continua fisicamente ligado. Prazo, limiares, comandos e toque iniciam o prazo correto.
- Migração testa ordem restore -> clear owner -> remove admin, rejeição da reposição, exceção, remoção assíncrona, idempotência e instalação sem autoridade. A migração só é marcada após confirmação.
- O receiver antigo continua com o mesmo nome para atualizar de v0.1.3, sem política force-lock; não há UI para o ativar e `onEnabled` retira uma eventual ativação manual; depois de confirmada a remoção é desativado no PackageManager, deixando de ser uma opção de administrador.
- Serviço não usa `lockNow`, `ACQUIRE_CAUSES_WAKEUP`, keyguard dismissal ou lançamentos de Activities. A única chamada a `setKeyguardDisabled` repõe `false` antes de retirar dono.
- Janela preta opaca, não focável, touch sink de gesto inteiro; remoção pedida por movimento/MQTT durante um gesto é adiada. Brilho é atributo apenas da janela; remover/terminar repõe preferência nativa, sem WRITE_SETTINGS.
- Câmara indisponível é apresentada como pausa; CameraX pode retomar quando disponível, com nova associação em falhas iniciais. Uma pausa longa descarta a referência antiga de luminância. Enquanto a pausa é conhecida, revela a app anterior; não força a câmara sobre outra app.

## Threat model / revisão adversarial

Ativos: conteúdo/input da app à frente, PIN/keyguard, credenciais MQTT, frames em memória e chave de assinatura. Fronteiras: Android/WindowManager e permissões, framework CameraX, intents/PendingIntents, mensagens do broker e CI com secrets de assinatura.

### Findings resolvidos / controlos verificados

1. **High (prevenido): perda de autoridade antes de restaurar keyguard.** `LegacyAdminMigration.run` verifica o resultado de restore antes de clearOwner. Exceções/falhas não retiram o dono e mantêm migração pendente. Testes cobrem a ordem/falha.
2. **Medium (resolvido): toque de despertar pode atravessar a janela.** `BlackOverlay` mantém alvo opaco até ACTION_UP/CANCEL e devolve true no listener; `hide()` adia remoção com gesto ativo. Não injeta eventos nem usa FLAG_NOT_TOUCHABLE. Contrato verificado estaticamente; comportamento Android/multitoque ainda exige checklist físico.
3. **Medium (resolvido): sobreposição/locks sobrevivem à paragem normal ou revogação.** `onDestroy` remove janela e liberta ambos os locks em finally; revogação é verificada a cada segundo e para o serviço. Remoção tolera janela já retirada pelo Android. Locks limitados e renováveis; morte do processo liberta tokens no sistema. Não promete sobrevivência a force-stop/políticas.
4. **Low residual: negação visual autorizada.** Quem controla o broker com ACL válida pode mostrar preto. Toque retira-o, controlo de sistema permanece disponível, sem imitar diálogos nem tentar tapar janelas protegidas. Permissão explícita/notificação persistente. Nenhuma recolha de input/texto.
5. **Low residual: MQTT sem TLS opt-in.** Aviso explícito e rede confiável; TLS padrão valida cadeia/hostname, credenciais cifradas localmente. Payload exato e limitado, retidos ignorados; sem execução de comandos/URLs. Recomendada ACL por dispositivo. Nenhum dado secreto em logs/código.
6. Componentes: launcher exportado ignora extras; serviço e boot não exportados; receiver legado exige BIND_DEVICE_ADMIN. Helpers manuais resolvem apenas Activities do sistema e fixam componente. PendingIntents imutáveis. Definições FLAG_SECURE e filtro de touches obscurecidos; não há AccessibilityService/servidor HTTP/WebView.
7. Supply chain/CI: sem novas dependências; OSV sem findings. Ações por SHA, contents:read no PR, secrets só na etapa de assinatura de tags do repo original; build unsigned/debug não acessa chave. Inventário/certificado públicos não são credenciais. Não se leu nem alterou a chave fixa.

**Veredito:** nenhum Critical/High aberto; nenhum Medium sem mitigação. Segurança de código aprovada com as limitações e validação física abaixo. A auditoria não certifica hardware nem substitui revisão independente.

## Limitações / critérios não comprovados fisicamente

- **Cobertura universal das barras não é cumprível com TYPE_APPLICATION_OVERLAY:** Android mantém janelas críticas acima. Usa-se máximo layout permitido/cutout; README, UI e release notes avisam. Não se adicionou privilégio extra para contornar isso.
- Brilho mínimo efetivo/auto brilho, toque/multitoque, manutenção de ecrã por lock legado com outra app, migração real sobre v0.1.3, CameraX em competição e reinício só foram revistos por código/lógica. **Não foram testados num tablet ou emulador funcional.**
- Não há promessa de desbloqueio: botão físico/PIN, políticas corporativas, bateria agressiva ou morte do serviço podem bloquear. O ecrã está ligado, com consumo contínuo; AMOLED preto não equivale a desligar o tablet.
- Checklist físico no README é o gate de compatibilidade do tablet. A publicação não deve ser descrita como validação física concluída.
