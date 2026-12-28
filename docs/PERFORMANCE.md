# Laboratório — modo leve 2.2, sem tocar na versão 2.1

Problema observado pelo usuário: o POCO parece pesar após abrir o novo painel.
Causa candidata confirmada no dumpsys da versão 2.1: quatro janelas transparentes de 720×1028 pixels, mesmo minimizadas, enquanto a versão original recolhia as suas para 56×56 dp.

Candidato: cada janela não selecionada passa a 56×56 dp e mantém uma WebView real, anexada, sem pausa de timers, sem reload e sem troca de perfil. Somente a barra nativa é ocultada. A janela selecionada preserva a geometria do painel. As outras contas são iniciadas em pequenos intervalos de 400 ms para reduzir o pico de abertura. A bolinha continua única, opacidade, teclado, reconexão e navegação permanecem. A alteração de viewport pode provocar reflow do jogo; validar no POCO. Não contornar restrições do Android ou do jogo.

Teste A/B: variantes .lab compiladas com COMPACT_BACKGROUND=false/true, mesma imagem Android 14, mesma sessão limpa, mesmas quatro páginas locais com canvas e heartbeat, mesma dimensão da tela. A/B mede área de janela, PSS dos processos do aplicativo/renderizadores WebView e amostras indicativas de CPU nos estados aberto e minimizado. O laboratório não reproduz carga real do PokeIdle, outras aplicações do POCO, ou uso prolongado; os números não são promessa de FPS/latência no aparelho. O APK de produção não contém URL da fixture, mantém package/assinatura histórica e versionCode 4.
