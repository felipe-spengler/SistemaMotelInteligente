# Atendente Virtual IA — Motel Inteligente (Fase 1B / MVP)

Microserviço Node.js + **Simulador Web de Interfone** para testar a recepcionista virtual por voz direto no **PC ou celular** antes de conectar o hardware (ESP32-S3 / ATA) à central telefônica.

## Como rodar em 2 minutos (PC local)

1. Copie o arquivo de exemplo e coloque suas chaves gratuitas:
   ```powershell
   cd atendente-ia
   copy .env.example .env
   ```
   - `GROQ_API_KEY`: gere gratuitamente em https://console.groq.com/keys
   - `GEMINI_API_KEY`: gere gratuitamente em https://aistudio.google.com/apikey
   - `SAFE_MODE=true` (padrão): **nunca** abre portão nem altera banco real durante os testes!

2. Instale e inicie:
   ```powershell
   npm install
   npm start
   ```

3. Abra no navegador do PC:
   - `http://localhost:3080`

## Como testar no Celular
- Para liberar o microfone no navegador do celular (Chrome/Safari exige HTTPS fora de `localhost`), basta subir este diretório direto no seu **Coolify** (usando o `Dockerfile` incluso com HTTPS automático!) ou expor via túnel temporário (`cloudflared tunnel --url http://localhost:3080`).

## Integração com o Banco Real do Motel (Opcional)
Quando quiser que a IA leia as suítes, períodos e preços reais de uma unidade (ainda mantendo `SAFE_MODE=true` para não abrir portão de verdade), preencha no `.env`:
- `MYSQL_HOST`, `MYSQL_USER`, `MYSQL_PASSWORD`, `MYSQL_DATABASE`
- A camada `erpService.js` já lê exatamente as tabelas `quartos`, `status` e `periodos_quarto` do **Motel Inteligente**.
