# Catálogo

Microsserviço de catálogo da plataforma Corpoário, estruturado com Java 25 e
Quarkus.

## Requisitos

- JDK 25
- Maven 3.9 ou superior
- Docker com Docker Compose

## Executar em desenvolvimento

Crie um arquivo `.env` na raiz do projeto com uma senha local do PostgreSQL:

```dotenv
DB_PASSWORD=uma-senha-local
```

Carregue as variáveis no terminal e inicie o banco e a aplicação:

```bash
set -a
. ./.env
set +a

docker compose up -d
mvn quarkus:dev
```

O Catálogo verifica os JWTs emitidos pelo Users; por isso, antes de iniciá-lo,
defina `JWT_PUBLIC_KEY_LOCATION` com a chave pública correspondente à chave de
assinatura do Users (por exemplo,
`export JWT_PUBLIC_KEY_LOCATION="file:///caminho/para/users-public.pem"`).
Veja [Autenticação](#autenticação).

Para parar o banco sem apagar os dados, execute `docker compose down`. Consulte
[a documentação do Docker](documentation/docker.pt-br.md) e
[a documentação do banco de dados](documentation/database.pt-br.md) para mais detalhes.

O modo de desenvolvimento disponibiliza a interface Swagger UI em
`http://localhost:8080/q/swagger-ui`. Os endpoints de health check e métricas
Prometheus ficam em `/q/health` e `/q/metrics`.

## Autenticação

`POST /collages` exige um JWT no cabeçalho `Authorization: Bearer <token>`.
`GET /collages`, `GET /collages/{id}` e `GET /artist-profile` continuam
públicos: funcionam sem token e ignoram um token inválido ou expirado, então
quem está com o token vencido ainda consegue ver o catálogo. Os tokens são
emitidos pelo Users em `POST /login`; o Catálogo apenas
os verifica, então precisa somente da chave **pública** do Users. Nunca copie a
chave privada para este serviço.

| Configuração | Valor |
| --- | --- |
| `JWT_PUBLIC_KEY_LOCATION` | Local da chave pública do Users (obrigatória em desenvolvimento e produção). |
| Emissor (issuer) | `users` |
| Expiração | Verificada sem tolerância de relógio; mantenha os relógios dos serviços sincronizados. |

| Status | Significado |
| --- | --- |
| `401 Unauthorized` | O token está ausente, malformado, expirado, assinado por outra chave ou emitido por outro emissor. A resposta não tem corpo, apenas o cabeçalho `WWW-Authenticate: Bearer`. |
| `403 Forbidden` | O token é válido, mas o claim `groups` não inclui o papel exigido pelo endpoint. A resposta não tem corpo. |

Os endpoints são negados por padrão: cada um precisa declarar `@PermitAll`
(público) ou `@Authenticated`/um papel (protegido); assim, um endpoint novo sem
anotação não é exposto por engano.

O acesso é baseado em papéis. Os papéis são os valores do claim `groups` do
token, que o Users define com o papel da conta. `POST /collages` exige
`ARTIST`; os endpoints `GET` continuam públicos.

Os papéis vêm do token como foi emitido; portanto, sozinhos, não indicam se a
conta continua ativa. Por isso `POST /collages` também consulta o Users, como
descrito a seguir. Não registre tokens em logs. Para testar no Postman, faça
login pelo Users e cole o token da resposta na variável `userToken` do ambiente
Local.

## Publicação e o serviço Users

Depois que o token e o papel `ARTIST` são aceitos e o corpo é válido,
`POST /collages` pergunta ao Users se a conta pode publicar. O Catálogo chama
`GET /internal/artist-authorisation` no Users por meio de um Quarkus REST Client
e repassa o token do chamador no cabeçalho `Authorization`. O Users busca a
conta em seu próprio banco e confirma que ela está ativa e tem o papel
`ARTIST`. Nem papel nem identificador informados no corpo da requisição ou no
token são considerados prova. A colagem só é salva quando o Users responde
`204 No Content`. Os endpoints `GET` nunca chamam o Users e continuam
funcionando quando ele está fora do ar.

| Resposta do Users | Resposta de `POST /collages` |
| --- | --- |
| `204 No Content` | `201 Created` |
| `401 Unauthorized` | `401 Unauthorized`: o Users não aceitou a credencial. A resposta tem o corpo de erro e o cabeçalho `WWW-Authenticate: Bearer`. |
| `403 Forbidden` | `403 Forbidden`: a conta não é de uma artista ativa. |
| Qualquer outro status, ou sem conexão | `503 Service Unavailable`. |
| Sem resposta dentro do tempo de leitura | `504 Gateway Timeout`. |

Essas respostas têm o corpo `{"status": 503, "error": "...", "message": "..."}`
e nunca incluem o token nem dados da conta. Em todos os casos a colagem não é
salva. O Catálogo nunca lê o banco de dados do Users.

O Catálogo registra um aviso no log para um `401` do Users (em geral indica que
a chave pública ou os relógios diferem), um status inesperado, uma falha de
conexão ou um timeout. O log traz só o resultado, nunca o token. Apenas o
timeout de leitura gera `504`; não conseguir conectar a tempo gera `503`.

| Configuração | Padrão | Significado |
| --- | --- | --- |
| `USERS_URL` | `http://localhost:8081` em desenvolvimento; obrigatória em produção (sem ela a aplicação não inicia) | Endereço base do Users. |
| `USERS_CONNECT_TIMEOUT_MS` | `2000` | Tempo para estabelecer a conexão. |
| `USERS_READ_TIMEOUT_MS` | `3000` | Tempo de espera pela resposta do Users. |

### Executar os dois serviços

Cada serviço tem seu próprio banco PostgreSQL; eles compartilham apenas o
contrato HTTP e a chave pública do Users.

1. Inicie o Users conforme o README dele (banco na porta `5434`, aplicação em
   `http://localhost:8081`, com seu par de chaves de assinatura).
2. Inicie o Catálogo como descrito acima (banco na porta `5432`, aplicação em
   `http://localhost:8080`), com `JWT_PUBLIC_KEY_LOCATION` apontando para a
   chave pública do Users.
3. Faça login pelo Users e envie o token retornado para `POST /collages`.

Com o Users parado, `POST /collages` responde `503` e os endpoints `GET`
continuam funcionando.

## Executar os testes

```bash
mvn test
```

Os testes usam um container PostgreSQL descartável, iniciado automaticamente
pelo Quarkus Dev Services; por isso, o Docker precisa estar em execução. Eles
nunca usam o banco de desenvolvimento nem `DB_URL`. Se o socket do Docker não
estiver no local padrão (por exemplo, no Colima), defina antes `DOCKER_HOST` e
`TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE=/var/run/docker.sock`.

Os testes de segurança estão em `ApiSecurityTest`. Eles assinam tokens com chaves
geradas para a execução e usam um servidor HTTP real no lugar do Users; por isso,
não precisam do serviço Users nem de arquivos de chave. Cobrem tokens forjados
(sem assinatura, HMAC, payload alterado, ainda não válidos), credenciais enviadas
por canais não suportados, o tratamento de papéis (só vale o claim `groups`,
diferenciando maiúsculas de minúsculas e nunca o corpo da requisição), métodos de
escrita não suportados e a garantia de que tokens não aparecem em respostas de
erro nem no log.
