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
públicos. Os tokens são emitidos pelo Users em `POST /login`; o Catálogo apenas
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

Os papéis são lidos do token como foi emitido, então o Catálogo não verifica se
a conta continua ativa. A consulta ao Users é tratada separadamente. Não
registre tokens em logs. Para testar no Postman, faça login pelo Users e cole o
token da resposta na variável `userToken` do ambiente Local.

## Executar os testes

```bash
mvn test
```

Os testes usam um container PostgreSQL descartável, iniciado automaticamente
pelo Quarkus Dev Services; por isso, o Docker precisa estar em execução. Eles
nunca usam o banco de desenvolvimento nem `DB_URL`. Se o socket do Docker não
estiver no local padrão (por exemplo, no Colima), defina antes `DOCKER_HOST` e
`TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE=/var/run/docker.sock`.
