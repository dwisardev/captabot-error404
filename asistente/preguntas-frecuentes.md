# Preguntas frecuentes del asistente

Respuestas sobre CaptaBot como producto (quien escribe es una PYME interesada). Son las mismas en los dos motores del chat:

- **Azure AI Language:** se cargan desde `azure/preguntas-frecuentes.tsv` (ver `README.md`).
- **Buscador local** (cuando Azure no está configurado): están en `api/src/main/java/pe/captabot/api/chat/PreguntasLocales.java`.

Si cambian una respuesta, cámbienla en los tres lugares: este archivo, el `.tsv` y `PreguntasLocales.java`.

| N.° | Tema | Frases de ejemplo | Respuesta |
|---|---|---|---|
| 1 | Horario | ¿A qué hora atienden? · ¿Cuál es su horario? · ¿Atienden los sábados? · ¿Hasta qué hora están abiertos? · ¿Trabajan los domingos? | El asistente de CaptaBot responde las 24 horas. Nuestros asesores atienden de lunes a viernes de 9:00 a. m. a 6:00 p. m. y los sábados de 9:00 a. m. a 1:00 p. m. |
| 2 | Ubicación | ¿Dónde están ubicados? · ¿Cuál es su dirección? · ¿Tienen oficina? · ¿Cómo llego? · ¿En qué distrito están? | Atendemos de forma virtual a empresas de todo el Perú. |
| 3 | Precios | ¿Cuánto cuesta? · ¿Qué precios tienen? · ¿Cuánto cobran por una página web? · Quiero saber el precio · ¿Tienen tarifas? | CaptaBot tiene tres planes: Básico, Profesional (recomendado) y Empresa. Precio según cotización. Incluye implementación con pago único. En Profesional y Empresa, los mensajes de WhatsApp que cobra Meta se facturan aparte, al costo. |
| 4 | Servicios | ¿Qué servicios ofrecen? · ¿A qué se dedican? · ¿Qué hacen? · ¿Hacen páginas web? · ¿Ofrecen marketing digital? | CaptaBot es un asistente virtual para su empresa: responde consultas por chat web, WhatsApp y Telegram, capta y califica prospectos y avisa a su equipo de ventas. |
| 5 | Formas de pago | ¿Cómo puedo pagar? · ¿Aceptan Yape? · ¿Puedo pagar con tarjeta? · ¿Aceptan transferencia? · ¿Puedo pagar en cuotas? | CaptaBot se contrata por suscripción. Las formas y condiciones de pago se detallan en su cotización. |
| 6 | Tiempo de entrega | ¿Cuánto demoran? · ¿En cuánto tiempo lo entregan? · ¿Cuál es el plazo? · ¿Lo tienen para esta semana? · ¿Cuántos días se demora? | El plazo de puesta en marcha depende de los canales y de sus preguntas frecuentes. Se lo indicamos en su cotización. |
| 7 | Garantía | ¿Tienen garantía? · ¿Dan soporte después? · ¿Qué pasa si algo falla? · ¿Incluye mantenimiento? · ¿Me ayudan después de la entrega? | El soporte depende del plan: Básico, soporte por correo; Profesional, soporte por correo y WhatsApp; Empresa, soporte prioritario. |

## Otras respuestas del chat

- **Cotizar o hablar con un asesor** ("quiero cotizar", "que me llame un asesor"): el chat pide consentimiento y los datos del cliente.
- **Cuando no entiende:** «Disculpe, no comprendí su mensaje. Puede elegir una opción, escribir su consulta con otras palabras o escribir «menú» para volver al inicio.»
- **«menú»** en cualquier momento vuelve al inicio.
