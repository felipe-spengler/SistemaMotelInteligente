# Especificação de Projeto (Specs): Atendente Virtual IA para Motéis
**Módulo Add-on SaaS — Ecossistema Motel Inteligente**

---

## 1. Visão Geral e Objetivo do Produto
Criar um módulo adicional de assinatura mensal (SaaS) integrado ao ERP **Motel Inteligente** que substitui (ou assiste) o atendimento telefônico humano na portaria e nos quartos por uma **Inteligência Artificial de voz**.

- **Proposta de Valor**: Eliminar a necessidade de investimento alto em totens touch screen (R$ 1.500–6.000+) e reduzir custos com folha de pagamento (recepcionista noturna/folguista), aproveitando a estrutura de interfones/PABX já existente no motel.
- **Escopo da Fase 1 (MVP)**:
  - Atendimento completo de **entrada** (valores, categorias livres, alocação de suíte e abertura de portão via sistema local).
  - Suporte a **dúvidas de hóspedes nos quartos** (Wi-Fi, hidro, ar-condicionado, regras, copa).
  - Triagem e **transferência física de chamada** para o caixa/atendente humano em casos de fechamento de conta/saída, pedido de atendimento humano ou timeout (> 20–25 s sem conclusão).

---

## 2. Arquitetura de Hardware (A "Caixinha Ponte" Universal)
Para não depender da marca ou modelo da central telefônica do cliente (Intelbras Corp 6000, HDL, Lider, etc.), o módulo emula um aparelho telefônico comum conectado a um ramal analógico.

### Opção de Produção em Escala — Placa Proprietária ESP32-S3 (~R$ 130,00)
- **Microcontrolador**: ESP32-S3 (N16R8) com Wi-Fi integrado.
- **Interface de Áudio**: Codec I2S (`ES8388` ou `MAX98357A` + `INMP441`) para conversão analógico/digital bidirecional.
- **Acoplamento Telefônico (DAA)**:
  - Acoplador óptico `PC817` (detecção de toque/Ring).
  - Relé 1 canal + resistor de ~600 Ω (simulação de fora do gancho e pulso Flash configurável de 300–600 ms para transferência).
  - Transformador isolador de áudio `600:600 Ω` + circuito híbrido balanceado (proteção elétrica e redução de ruído).
- **Opcional (Identificação de Ramal)**: Decodificador DTMF/FSK (`MT8870`) para ler BINA interno da central e identificar origem (Portaria Entrada, Saída ou Suíte X).

### Cuidados Obrigatórios de Linha Analógica (Áudio e Estabilidade)
- **Controle de Eco (2 fios / Sidetone)**: na Fase 1, operar em **Half-Duplex inteligente** (pausar envio de captura/VAD enquanto o TTS estiver reproduzindo na linha + ~150 ms de guarda) para impedir que a IA ouça a própria voz.
- **Detecção de Desligamento (Disconnect)**: centrais analógicas frequentemente enviam tom de ocupado (425 Hz) em vez de cortar tensão quando o cliente desliga. O firmware deve soltar o relé automaticamente em caso de:
  1. Silêncio prolongado (~10–12 s) ou detecção de tom repetitivo de ocupado;
  2. Timeout absoluto de chamada (60–90 s);
  3. Timeout de atendimento sem alocação (20–25 s → transfere ao humano).
- **Atalho Recomendado para o Piloto #1**: um **ATA FXO pronto** (ex: *Grandstream HT813* ou *Intelbras ATA*, ~R$ 200–350) já oferece DAA homologado, proteção contra surtos, Ring, Flash, DTMF, BINA e AEC em hardware — permitindo validar o software em campo rapidamente antes de fabricar a PCB ESP32-S3 em escala.

### Topologia na Recepção
- **Ramal Principal (ex: Ramal 20)**: conectado à Caixinha IA (recebe chamadas da portaria e dos quartos).
- **Ramal de Transbordo / Caixa (ex: Ramal 21)**: telefone físico do funcionário humano, destino das transferências de saída/fechamento ou fallback.

---

## 3. Arquitetura de Software e Stack Tecnológica (Fase 1 — Custo Zero/Baixo)
Pipeline em cascata via **WebSocket** entre o cliente de áudio (Simulador Web na Etapa 1 / ESP32-S3 ou ATA SIP na Etapa 2) e o serviço de voz na VPS (Node.js ou Python):

1. **Captura e Envio (Cliente → VPS)**: atende a chamada, detecta fala via VAD e transmite o áudio via WebSocket.
2. **Transcrição / STT (Ouvir)**:
   - **Primário**: Groq API (`whisper-large-v3-turbo`, latência ~0,2 s).
   - **Fallback contra Rate Limit (`HTTP 429`)**: interface `SttProvider` com fallback automático para `whisper.cpp` local na VPS ou API paga sob demanda.
3. **Cérebro e Regras / LLM (Pensar)**:
   - **Gemini Flash** (ou `gpt-4o-mini`) carregado com o contexto estruturado do motel e equipado com **Function Calling (Tools)**.
4. **Síntese de Voz / TTS (Falar)**:
   - **Opções PT-BR recomendadas**: **Edge TTS (`pt-BR-FranciscaNeural`)** para testes/MVP, **Azure / Google Cloud Neural TTS** (free tier 500k–1M caracteres/mês cobre 5–10 motéis a R$ 0), ou **Piper TTS (`pt_BR-faber-medium`)** 100% offline na CPU da VPS (~100 ms). *(Evitar Kokoro para PT-BR enquanto o sotaque nacional não estiver maduro.)*
   - **Streaming por frase**: sintetizar e enviar o áudio frase por frase conforme o LLM responde para manter a latência percebida abaixo de 1–1,5 s.
5. **Execução Física Segura via MQTT (Nuvem ↔ PC Local)**:
   - Ações críticas (`alocar_suite`, `solicitar_fechamento`, `chamar_humano`) **não devem alterar apenas o MySQL remoto**. A VPS envia o comando via **MQTT** para o `VerificaComandosRemotos.java` no PC local do motel, que executa com lock em `CacheDados`, atualiza a `TelaPrincipal`, aciona o Arduino (portão da suíte + portão entrada) e devolve confirmação via MQTT (~200–300 ms) antes de a IA confirmar o número da suíte ao cliente.
6. **Fallback de Segurança (Offline / Latência)**:
   - Se a internet cair ou a resposta exceder o limite configurado, a caixinha reproduz um aviso local ou desarma/transfere para tocar o telefone físico do funcionário humano.

---

## 4. Fluxos de Atendimento e Ações da IA (Tools)

### Fluxo A — Entrada de Novos Clientes
- **Gatilho**: Cliente liga da portaria ou pergunta sobre quartos, valores, disponibilidade ou pernoite.
- **Tools**:
  - `consultar_suites_disponiveis()`: consulta em tempo real as suítes `livre` (e limpas) por categoria, com descrição comercial e valores vigentes (período, hora adicional, pernoite).
  - `alocar_suite(categoria, tipo_estadia)`: solicita via MQTT ao ERP local a alocação da melhor suíte livre da categoria, abre o portão da garagem + portão de entrada via Arduino e retorna o número exato da suíte confirmada.
- **Regra de Timeout**: se em ~20–25 s não houver decisão clara ou após 2 tentativas sem entendimento, aciona automaticamente o **Fluxo C (Transbordo Humano)**.

### Fluxo B — Dúvidas de Hóspedes (Quartos)
- **Gatilho**: Cliente pergunta senha do Wi-Fi, funcionamento da hidro/ar-condicionado/TV, regras de pernoite, copa ou itens extras.
- **Ação**: IA responde imediatamente com base no cadastro estruturado do motel (sem acionar funcionários).

### Fluxo C — Fechamento de Conta, Saída e Transbordo Humano
- **Gatilho**: Cliente pede a conta, diz que quer sair/encerrar, liga da portaria de saída, pede para falar com um atendente ou estoura o timeout.
- **Tools**:
  - `registrar_pedido_fechamento(numero_suite, motivo)`: notifica via MQTT a `TelaPrincipal` do caixa (som + aviso visual) indicando que a suíte pediu fechamento/ajuda.
  - `transferir_chamada(ramal_destino)`: instrui o hardware (ESP32/ATA) a executar Pulso Flash + tons DTMF para o ramal do caixa (ex: `21`) e encerrar a ponta da IA.

---

## 5. Requisitos de Sistema: Tela de Configuração no ERP (Base de Conhecimento)
Cadastro estruturado por motel (tabela `config_ia_atendente` + campo `descricao_ia` em `quartos`/categorias), alimentando o prompt do LLM sem reprogramação:

### Bloco 1 — Identidade e Infraestrutura Telefônica
- Nome Fantasia do Motel (apresentação da IA).
- Ativo/Inativo + Horário de funcionamento da IA (ex: 24h ou apenas madrugada 22h–07h).
- Timeout de transbordo automático em segundos (padrão: `20s`).
- Ramal de Transbordo / Caixa (ex: `21`).
- Tempo de Pulso Flash em ms (padrão: `300ms` para Intelbras).
- Mapeamento de Ramais (JSON / tabela auxiliar: `ramal -> origem`, ex: `290 = Portaria Entrada`, `291 = Portaria Saída`, `201 = Suíte 01`).

### Bloco 2 — Dados Operacionais e Regras Gerais
- Rede (SSID) e Senha do Wi-Fi.
- Formas de pagamento aceitas (PIX, Crédito, Débito, Dinheiro) e momento da cobrança (entrada ou saída).
- Regras de pernoite (horário início/fim, dias válidos, tolerância de atraso).
- Políticas e restrições (proibição de menores de 18 anos, pets, taxa por pessoa adicional).

### Bloco 3 — FAQ Estruturado e Equipamentos
- Instruções da Hidromassagem (como ligar, tempo de enchimento, aviso para não ligar vazia).
- Instruções de Ar-Condicionado / TV / Automação / Som Bluetooth.
- Cardápio / Copa (horário de funcionamento e como pedir).
- Itens extras / Empréstimos (secador, carregador, toalha extra — cortesia ou pago).

### Bloco 4 — Categorias e Suítes (Dinâmico do Banco)
- Lido automaticamente das tabelas existentes (`quartos`, `status`, períodos/valores), adicionando o campo **`descricao_ia`** por categoria/suíte (ex: *"Suíte com banheira de hidromassagem, iluminação LED, cadeira erótica e garagem privativa"*).

---

## 6. Roadmap de Desenvolvimento e Validação

| Fase | Entregável | Teste / Validação |
| :--- | :--- | :--- |
| **Fase 1A — Base & ERP** | Tabela `config_ia_atendente`, coluna `descricao_ia`, tela de configuração no painel web (`site-motel`) e handlers MQTT no Java (`alocar_suite` / `alerta_ia`). | Cadastro real em 1 filial e teste de comandos MQTT até a `TelaPrincipal`. |
| **Fase 1B — Motor de Voz + Simulador Web** | Microserviço Node.js/Python (WebSocket + Groq STT + Gemini Flash Tools + TTS PT-BR) + **página Simulador de Interfone** acessível pelo navegador do **PC ou celular**. | Conversar pelo microfone do celular/PC simulando Portaria e Suítes, medindo latência, timeout de 20s e alocação real de quarto + Arduino. |
| **Fase 2 — Ponte Telefônica Real** | Integração física no ramal analógico do PABX (ATA FXO para piloto rápido e/ou ESP32-S3 + DAA próprio). | Teste em bancada com central real: Ring, áudio sem eco, Flash + DTMF para Ramal 21, desconexão automática e fallback offline. |
| **Fase 3 — Piloto em Produção** | Instalação no Ramal 20 de 1 motel piloto em modo assistido com monitoramento ao vivo. | Ajustes finos de prompt, ruído ambiente e métricas de taxa de resolução autônoma. |

---

## 7. Fora de Escopo da Fase 1
- Cobrança automatizada na saída (integração TEF/PIX na cancela → Fase 2).
- Reconhecimento de placa por câmera (LPR).
- APIs pagas de voz *Speech-to-Speech* em tempo real (OpenAI Realtime / ElevenLabs) — avaliadas apenas se o pipeline em cascata não atingir a latência/qualidade desejada nos testes.
