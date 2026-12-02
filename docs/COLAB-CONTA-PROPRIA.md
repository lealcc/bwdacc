# Meu bwdacc no Colab, com minha conta

Quer enviar o prompt pelo Android e receber a imagem automaticamente no Vault? Esta configuração é feita uma vez. Use o navegador de um computador para acompanhar o Colab e o celular para ler o QR. A GPU vem do Colab. Você pode usar seu próprio projeto Google sem pedir cadastro ao desenvolvedor.

Para experimentar uma imagem direto no navegador, [abra o teste de uma célula](COLAB.md). Ele dispensa os passos abaixo.

## 1. Preparar o Google

1. Entre com a **mesma conta Google** no navegador e no Android com Google Play Services. [Crie um projeto](https://console.cloud.google.com/projectcreate), por exemplo **Meu bwdacc**. Selecione esse projeto no topo das próximas telas. A configuração não exige vincular um cartão ao projeto. Para uso pelo app, confira seu [saldo de unidades do Colab](https://research.google.com/colaboratory/faq.html#limitations-and-restrictions) antes de reservar GPU.
2. Clique em **Ativar** na [API Google Drive](https://console.cloud.google.com/apis/library/drive.googleapis.com) e na [API Colab](https://console.cloud.google.com/apis/library/colaboratory.googleapis.com).
3. Em [Google Auth Platform](https://console.cloud.google.com/auth/overview), clique em **Começar**. Dê um nome reconhecível ao app, use seu e-mail para suporte e contato, escolha **Externo** e revise os termos apresentados pelo Google. Em [Público-alvo](https://console.cloud.google.com/auth/audience), deixe **Em teste** e adicione seu próprio e-mail Google em **Usuários de teste**.
4. Em [Acesso a dados](https://console.cloud.google.com/auth/scopes), clique em **Adicionar ou remover escopos**. Pesquise os dois endereços abaixo ou use a entrada manual. Atualize e salve.

```text
https://www.googleapis.com/auth/colaboratory.readonly
https://www.googleapis.com/auth/drive.file
```

## 2. Criar seu aplicativo e notebook

1. Abra o [assistente em uma sessão privada de CPU](https://colab.research.google.com/github/lealcc/bwdacc/blob/main/desktop/colab/configurar.ipynb). Confira os termos do Android SDK, marque a caixa se concordar e clique em **▶**.
2. Na primeira vez, digite **n** e pressione Enter. Crie uma senha nova para assinar atualizações. Guarde **minha-assinatura.p12** e a senha em local privado. O assistente mostra **Pacote** e **SHA-1**. Deixe a célula aberta.
3. Em [Clientes](https://console.cloud.google.com/auth/clients), clique em **Criar cliente → Android**. Copie **Pacote** e **SHA-1** do assistente para os campos correspondentes. Clique em **Criar**. O Google reconhece o APK por essa combinação.
4. Ainda em **Clientes**, no **mesmo projeto**, crie outro cliente do tipo **Aplicativo da Web**. Em **Origens JavaScript autorizadas**, adicione exatamente `https://lealcc.github.io` (sem caminho). Deixe redirecionamentos em branco. Essa é a página estática que abre a autorização do Google no notebook. [Código da página](colab/drive-session.js)
5. Copie **ID do cliente** do aplicativo Web, que termina em `.apps.googleusercontent.com`, cole no assistente e pressione Enter. O único dado do cliente solicitado é esse ID público. Mantenha em privado a senha, a assinatura e qualquer segredo do Google.
6. Baixe e extraia **meu-bwdacc.zip**. Se um download ficar bloqueado, use **Arquivos → bwdacc-particular** na lateral do Colab. Confira que salvou também a assinatura. Em **Ambiente de execução**, desconecte e exclua o ambiente de configuração.

## 3. Gerar e receber no celular

1. Transfira **bwdacc-pessoal.apk** para o Android e abra o arquivo. Se solicitado, permita a instalação por essa fonte. O ícone é **bwdacc pessoal** e tem Vault próprio.
2. No [Colab](https://colab.research.google.com/), clique em **Arquivo → Fazer upload de notebook**, escolha **meu-bwdacc.ipynb** do ZIP e salve uma cópia particular no Drive. Nas próximas vezes, abra essa cópia.
3. Selecione uma GPU, por exemplo T4. Deixe **Primeira imagem · MOSS** e clique em **▶**. Ao terminar a preparação, confira o número do seu projeto na área de autorização e clique em **Autorizar arquivo do bwdacc**. Use a conta adicionada no passo 1.
4. No **bwdacc pessoal**, abra **Ajustes → Conexão → PC ou Google Colab**. Leia o QR ou cole o convite. Escolha a mesma conta e confira as permissões. Deixe a aba do Colab aberta e ativa.
5. No app, envie *Um barco de papel em um lago ao amanhecer*. Abra o **Vault** e confira a imagem. Ao terminar, clique em **Liberar GPU** e confira **Ambiente de execução → Gerenciar sessões**.

**Nas próximas sessões**, repita apenas os passos 3 a 5. Para trocar de ferramenta, use o [guia dos pacotes](COLAB.md). Para atualizar o APK pelo assistente, responda **s** e use seu arquivo .p12 e sua senha. Uma assinatura nova cria outro aplicativo, com outro Vault e outro cadastro Android.

## Se travar

- **Acesso bloqueado** — confira se seu e-mail está nos testadores do seu projeto. Use o APK e o notebook do mesmo ZIP. As alterações do Google podem levar alguns minutos. O modo de teste pode pedir nova autorização periódica.
- **Origem inválida** — confira a origem exata no cliente Web e o número do projeto exibido no notebook. Permita o pop-up do Google.
- **Convite expirado** — clique em **Novo convite**. Cada convite dura dez minutos e vale para um pareamento. Se o navegador suspender a aba, volte ao Colab.
- **Arquivo da sessão inacessível** — confira se os dois clientes estão no mesmo projeto e se o navegador e o Android escolheram a mesma conta. [Como funciona o acesso por arquivo](https://developers.google.com/workspace/drive/api/guides/api-specific-auth)

O pedido passa criptografado pelo arquivo da sessão no Drive. O Drive pode guardar revisões. A máquina do Colab precisa processar o conteúdo em claro e mantém arquivos temporários durante a sessão. Mantenha o notebook, os resultados e o convite privados.
