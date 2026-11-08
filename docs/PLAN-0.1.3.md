# Plano v0.1.3 — assinatura fixa de releases

Objetivo aprovado: eliminar a reinstalação em cada versão, substituindo a assinatura debug efémera por uma chave de release fixa, sem mudar a funcionalidade da app.

1. Gerar RSA 4096/SHA256withRSA com keytool, certificado genérico CN=Wake Up JH e validade de 40 anos. Password aleatória forte; PKCS12 usa a mesma password para store/key. Não imprimir valores nem colocá-los em argv, repo ou logs.
2. Guardar os quatro valores aprovados em Actions secrets do repo via stdin do gh. Manter backup cifrado AES-256-GCM em /workspace/wake-up-jh-signing/ (0700), com chave de recuperação local separada e protegida (0600/0700). Só o diretório do backup é reportado; nenhum segredo sai em chat/logs.
3. Gradle configura release signing apenas a partir de variáveis de ambiente; sem elas compila release unsigned (nunca fallback debug). Builds CI de PR continuam debug/unsigned e sem referências a secrets.
4. Workflow por tag em main: testes/lint sem secrets; só o passo assembleRelease recebe os secrets, descodifica PKCS12 num diretório temporário privado, valida obrigatoriedade e apaga temporários. Sem secrets expostos a checkout/setup/PRs ou publicação. Verificar assinatura/fingerprint fixo e debuggable=false antes de anexar wake-up-jh-vX.Y.Z.apk + SHA-256 à release normal/latest.
5. Testes de contrato de CI/assinatura/backup onde possível, build unsigned/debug e release local assinada em ambiente isolado sem logs sensíveis; revisão obrigatória de secret handling. PR, CI verde, self-merge com identidade noreply e release v0.1.3.

Gate: uma última remoção/reinstalação da versão debug será necessária (assinatura diferente, perda de definições; Device Owner pode exigir reposição). Depois, versões release com o mesmo certificado e versionCode crescente instalam por cima. Não rodar a chave sem nova autorização. Perda/compromisso da chave é risco de supply chain; acesso de escrita/tag/workflow e backup têm de permanecer controlados.
