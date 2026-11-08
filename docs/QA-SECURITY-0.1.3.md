# QA, revisão e segurança — v0.1.3

## Âmbito e identidade

Alteração limitada à assinatura estável, versão 0.1.3/versionCode 4, pipeline/testes e documentação PT-PT. Funcionalidade de câmara, administrador, keyguard, MQTT e contrato de não abrir atividades no despertar preservados. Commits/merge com a identidade noreply configurada localmente; nenhum email pessoal em ficheiros. Sem alterações a definições GitHub, exceto os quatro Actions secrets explicitamente autorizados. Repositório continua privado.

## Gates locais

- Build debug e release unsigned sem variáveis de assinatura: sucesso.
- 61 testes JVM: 0 falhas/erros. 19 testes Python de fronteira de assinatura/verificador/contratos de workflow: sucesso.
- Lint debug e release: 0 erros, 25 avisos em cada variante (APIs legadas/descontinuações/UX já existentes, sem esconder erros).
- Inventário runtime: 38 coordenadas Maven; consulta OSV batch sem advisories devolvidos. Não equivale a garantia de ausência de vulnerabilidades desconhecidas; toolchain/dependências fixadas e wrapper com checksum.
- Duas compilações assinadas independentes verificadas com o mesmo certificado. Scan dos ficheiros do checkout/build e de todas as entradas dos APKs sem passwords/keystore base64 reais retidos.
- Verificação real de assinatura com apksigner e metadados com aapt; comparação obrigatória com o SHA-256 público versionado. APK não depurável, pacote app.wakeupjh, versão correspondente à tag.
- Testes negativos: certificado incorreto, segundo signer (mesmo certificado), formatos apksigner antigos e Build Tools 37, ausência de contagem de signers, APK depurável, pacote/versão/tag inválidos, segredo ausente/base64 inválido e falha/exceção do Gradle recusados. Limpeza de temporários verificada no sucesso e nas falhas.
- Sem dispositivo físico ligado: não foi testada instalação/atualização real, nem câmara/keyguard no tablet. A validação física do README continua obrigatória.

## Revisão de segurança e segredos

- Chave RSA 4096, certificado SHA256withRSA CN=Wake Up JH, validade de 40 anos, sem dados pessoais. Password gerada por CSPRNG (48 bytes de entropia antes de codificação); PKCS12 usa a mesma password forte para store/key.
- Chave existente reutilizada; nunca gerar outra automaticamente numa falha/reexecução. Quatro secrets guardados via stdin de gh; sem valores em argv/chat/logs/repositório. O certificado/fingerprint são públicos, não credenciais.
- Backup cifrado AES-256-GCM fora do checkout; diretório 700 e ficheiros 600. Chave de recuperação local separada, igualmente 700/600. Integridade/desencriptação da cópia persistida verificada em memória. A cifra protege uma cópia isolada do ficheiro, não um compromisso completo do computador que também alcance a chave de recuperação.
- CI de PR, incluindo forks: contents:read, zero referências a signing secrets. Checkout sem credenciais persistidas; todas as ações fixadas a commits de 40 caracteres. Não se usa pull_request_target.
- Release só em push de tag estável no repo original e ancestral de main. Validação/testes/lint/downloads sem segredos. Só o passo Python de assinatura recebe os quatro secrets; chave temporária 600 em diretório 700, retirada do ambiente base64 do processo Gradle, build offline sem daemon/configuration-cache/build-cache, histórico Gradle em diretório temporário privado removido no fim. Passwords apenas no ambiente do processo de assinatura.
- Nenhum segredo no passo de publicação. Token de contents:write apenas exigido pelo job de publicação de releases; GH_TOKEN explicitamente injetado apenas no passo gh final. Artigos publicados limitados a APK e checksum, não diretórios/caches/keystores. Runner efémero; nenhum cache de signing é publicado/restaurado.
- Falta parcial/total de segredos em release obrigatória falha fechada; sem fallback debug. APK só publicável após apksigner validar assinatura e certificado fixo; aapt recusa debuggable e versão/pacote incorretos.
- Componentes exportados/rede inalterados: launcher e AdminReceiver protegido por BIND_DEVICE_ADMIN; serviço/boot privados; cleartext HTTP desativado e MQTT TCP só por opção explícita. Nenhuma nova permissão ou API de abertura de atividade. Não há PIN bypass.

## Veredito

Sem achados Critical/High identificados nesta revisão. Riscos residuais: poder de um administrador GitHub que possa alterar workflows/tags, perda/compromisso da chave, acesso total ao computador e limitações físicas/OEM da câmara. Assinatura estável corrige a limitação da chave debug efémera, mas não elimina estes riscos. A migração de debug exige uma última remoção/reprovisionamento; futuras versões com a mesma chave e versionCode crescente atualizam por cima. Confirmar CI do PR/main e release antes de anunciar a entrega.
