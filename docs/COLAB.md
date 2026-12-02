# bwdacc no Google Colab

## Primeira imagem no próprio celular

1. [Instale o bwdacc dev no Android](https://github.com/lealcc/bwdacc/releases/download/android-v0.20.0-dev/bwdacc-dev.apk). Abra o [notebook no Colab](https://colab.research.google.com/github/lealcc/bwdacc/blob/main/desktop/colab/bwdacc.ipynb) no navegador do celular com sua conta Google. Se quiser, salve uma cópia no seu Drive.
2. Em **Ambiente de execução → Alterar tipo de ambiente de execução**, escolha **T4 GPU** se disponível. Deixe **Primeira imagem · MOSS** e toque em **▶**. O primeiro preparo baixa cerca de 15,5 GB na máquina do Google. Aguarde a caixa de texto.
3. Em **Teste no próprio notebook**, escreva *Um barco de papel em um lago ao amanhecer*. Toque em **Gerar imagem**. Quando aparecer a prévia, toque em **Baixar imagem**. Para esse teste basta a caixa de texto. A autorização do arquivo é opcional e serve para pareamento.
4. Abra **Vault → ícone de imagem (Importar imagens)**. Escolha o PNG em **Downloads**.
5. Toque em **Liberar GPU**. Em **Ambiente de execução → Gerenciar sessões**, confira que o ambiente encerrou. Se a preparação parar com erro, encerre a sessão por esse mesmo menu.

A disponibilidade de GPU e a duração da sessão dependem das cotas do Google. [Limites do Colab](https://research.google.com/colaboratory/faq.html#limitations-and-restrictions)

## Enviar pelo Android e receber direto no Vault

**[Criar meu próprio kit de pareamento](COLAB-CONTA-PROPRIA.md)**. Use essa opção para ter seu próprio login Google e seu APK, sem pedir convite ao desenvolvedor. Na primeira vez, o assistente prepara o kit em CPU. Depois, abra seu notebook com GPU, escolha um pacote, toque em ▶ e autorize o arquivo. Leia o QR em **Ajustes → Conexão → PC ou Google Colab**. Mantenha o notebook aberto. O app identifica o pacote e o perfil de memória.

O pareamento do APK público usa o projeto de prévia com testadores cadastrados. Para esse caso, use o notebook público. Para o kit pessoal, use os dois arquivos do seu ZIP. A integração pelo app requer saldo positivo de unidades de computação no Colab gerenciado. A conta e o saldo são de quem executa o notebook.

## Escolher a ferramenta

O teste direto no navegador usa MOSS. Para as outras funções, pareie o Android. Escolha **PACOTE** antes de rodar a célula. O notebook monta o ComfyUI, busca os modelos e as LoRAs de aceleração previstos no pacote, verifica os arquivos e confere os nodes carregados. Para trocar, espere a fila terminar, confira os resultados no Vault, mude o pacote e rode a célula de novo. Leia o novo QR. A mesma máquina reaproveita os downloads válidos.

| Função | Pacote | Perfil mínimo do catálogo | Pesos aproximados |
|---|---|---:|---:|
| Primeira imagem | MOSS | 16 GB (T4) | 15,5 GB |
| Imagem rápida | Kromoss 8 passos | 16 GB | 16,6 GB |
| Texto e caixas | Ideogram e TurboTime | 24 GB | 30,3 GB |
| Fotografia | Krea RAW, Turbo e 4 passos | 24 GB | 32,2 GB |
| Edição, expansão, fundo e ampliação | Klein e UltraSharp | 8 GB | 13 GB |
| Criação, animação e extensão de vídeo | MiniMax e Turbo | 16 GB | 45,6 GB |
| Edição de clipes | MiniMax Ref2VA e Turbo | 16 GB | 66,6 GB |
| Ampliar vídeo | Open-H3 compacto | 24 GB | 46,5 GB |
| Ampliar vídeo | Open-H3 completo | 24 GB | 80,6 GB |
| Composição, objetos e mapas | Fragmentos | 8 GB | 0,9 GB + mapas |
| Histórias, roteiros e prompts | Escrita com Qwen 2.5 3B | 8 GB | 2,1 GB |
| Sincronizar fala | MuseTalk 1.5 | 8 GB | 2,2 GB |
| Edição com arquivo próprio | Snofs Klein | 24 GB | 27,2 GB |

Os tamanhos estimam disco para pesos no primeiro perfil disponível. Bibliotecas e saídas requerem espaço adicional. O perfil indica a seleção de workflow, e o consumo real varia com resolução e duração. Comece com uma imagem ou um clipe curto de 0,33 MP. Se faltar espaço, salve os resultados e abra um ambiente novo.

Para Snofs, envie uma cópia autorizada do arquivo indicado para **Arquivos → /content** e rode a célula novamente. Alguns mapas baixam pesos no primeiro uso. O agente Bonsai usa o Desktop. Respeite as licenças dos [modelos e workflows](../WORKFLOWS.md).

**Validação da prévia:** MOSS foi testado com T4 até o Vault no Galaxy. Os demais pacotes passaram por conferência de catálogo e dependências. Falta executar cada combinação em GPU real.
