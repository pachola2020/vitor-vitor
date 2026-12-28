# PokeIdle Contas 2.1 — atualização da janela original

Base: versão 2.0 (versionCode 2) de vitor-vitor. Mesmo package com.duascontas.pokeidle e mesma assinatura histórica de debug para atualizar sobre a instalação existente. Não limpar dados durante a instalação; os diretórios WebView conta1, conta2 e conta3 e hunt são mantidos, conta4 é novo.

## Comportamento
- Quatro WebViews em quatro processos próprios, ligados a um único serviço controlador em primeiro plano. Cada aba preserva seu armazenamento e login. O Hunt antigo fica acessível no botão H, sem ocupar aba de conta.
- Ao trocar/minimizar, não destruir, pausar, recarregar ou comprimir o WebView. A janela não escolhida fica com alpha zero e sem foco/toque, viewport mantido. Minimizando tudo, apenas a bolinha 1 do controlador é mostrada, movível; clicando retorna à mesma aba e tamanho.
- Transparência 100/50/25%; teclado explicitamente habilitado/desabilitado, arrastar/resize, recarga individual/todas, fechar tudo. Notificação única. Persistência da geometria no controlador.
- Repetir tentativa em 5 s após falha da navegação principal; ao detectar falta de internet, aguardar retorno e recarregar. Recuperar WebView perdido pelo Android usando o mesmo perfil e URL. O Android pode ocultar sobreposição em telas protegidas (exemplo: Configurações); não tentar contornar. A manutenção das sessões depende do servidor, do Android, do WebView e da bateria; nenhum login ou jogo real foi simulado em nome do usuário, nem há injeção no jogo.
- A assinatura antiga estava embutida no workflow público e não é adequada para distribuição segura de longo prazo. Este candidato preserva a compatibilidade da instalação já existente; jamais incluir credenciais pessoais ou segredos no GitHub. Planejar migração de assinatura se a aplicação for distribuída.

## Homologação
Build + testes de estado + teste Android 14 em emulador, sem contas reais. O candidato de produção mantém a URL original; a variante separada .lab usa páginas exclusivamente locais para comprovar heartbeat simultâneo e isolamento de cookies/localStorage. O primeiro ensaio de produção confirmou a troca das quatro abas sem recriar processos; o emulador terminou antes da transparência/minimização. Testar no POCO: instalar por cima sem limpar dados, confirmar os logins de 1–3 e login independente 4, trocar 1→2→3→4→1, minimizar/reabrir, transparência, teclado, app externo, reativar após cair a internet. Só a validação física confirma sessões reais e consumo de RAM/bateria.
