# Wake-up JH v0.1.4

- Ecrã preto opaco com brilho mínimo por janela, sem alterar brilho global nem bloquear o tablet.
- Movimento ou toque retiram o preto; o primeiro gesto é consumido e não carrega na app abaixo. Nunca abre outra app.
- Ecrã mantido ligado durante o serviço, mesmo com outra app à frente. Parar remove preto e liberta locks.
- Sem ativação de administrador/dono; migração restaura keyguard antes de remover os papéis antigos. Receiver sem políticas apenas para atualizar de versões anteriores, desativado depois de confirmada a remoção.
- Botões PT-PT para sobreposição e configurações de bateria; mantém sensibilidades, 30s, nome, MQTT opcional/discovery e autostart sujeito ao Android.
- Câmara ocupada aguarda e tenta retomar automaticamente.

**Atualizar:** parar deteção na v0.1.3, instalar por cima (mesma chave fixa), abrir a app para migrar, permitir Mostrar sobre outras apps e câmara, escolher bateria Sem restrições e guardar/iniciar. Não desinstalar nem repor de fábrica.

**Limites:** sem testes físicos/instrumentados nesta versão. As barras/gestos/indicadores de privacidade e janelas protegidas podem continuar por cima: uma sobreposição normal não os pode tapar universalmente. Brilho mínimo, competição de câmara e lock de ecrã legado exigem teste no tablet. Não é suspensão real nem garantia de poupança de bateria; botão de energia/PIN/políticas de sistema continuam a funcionar. Ver README e checklist.

APK release não depurável, assinado com a chave fixa da v0.1.3; ficheiro .sha256 incluído. Testes de lógica/contrato e CI não substituem ensaio físico.
