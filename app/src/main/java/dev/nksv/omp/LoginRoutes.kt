package dev.nksv.omp

val loginRoutes=listOf(
 LoginRoute("openai","openai-codex","ChatGPT",setOf("auth.openai.com")),
 LoginRoute("anthropic","anthropic","Claude Pro / Max",setOf("claude.ai")),
 LoginRoute("google","google-ai-ultra","Google AI Ultra",setOf("accounts.google.com")),
 LoginRoute("openrouter","openrouter","OpenRouter",setOf("openrouter.ai")),
 // Device flows open the verification page, not the token endpoint.
 LoginRoute("moonshot","kimi-code-global","Kimi Code Global",setOf("www.kimi.ai")),
 LoginRoute("moonshot","kimi-code","Kimi Code China",setOf("www.kimi.com")),
 LoginRoute("mistral","mistral","Mistral Vibe",setOf("console.mistral.ai")),
 LoginRoute("xai","xai-oauth","SuperGrok / X Premium+",setOf("accounts.x.ai","auth.x.ai")))
