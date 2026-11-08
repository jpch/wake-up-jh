## v0.1.0 — protótipo de validação

- Movimento local pela câmara frontal (~1 análise/s), duas sensibilidades e prazo de inatividade ajustável (30s por omissão).
- Controlo do ecrã sem substituir a app aberta; administrador/dono do dispositivo, definições pelo ícone sem PIN.
- MQTT opcional (desligado de origem), descoberta Home Assistant, sensor de movimento, switch do ecrã e LWT.
- Sem gravação ou transmissão de imagens; credenciais cifradas; CI com build, testes JVM e lint.

**APK assinado com chave debug efémera do runner; não é uma distribuição de produção e futuras atualizações podem exigir reinstalação/reposição em modo dono.** Nenhum segredo/chave de release foi criado.

**Compatibilidade física ainda não validada.** Primeiro confirmar que o tablet mantém a câmara a funcionar com o ecrã realmente apagado. Android 15+ exige retoma manual após arranque: abrir notificação/ícone e Guardar e aplicar. Não promete arranque de câmara irrestrito por BOOT_COMPLETED. Ver README para instalação ADB e checklist.
