# deploy

Everything needed to run the server outside the IDE. Added during milestone M1:

- `docker-compose.yml`: the Ktor server and PostgreSQL
- `Dockerfile`: image for the server
- `.env.example`: variables to copy to `.env` (the real `.env` is git-ignored)
- `coturn/`: TURN configuration for calls (milestone M3/M4)
