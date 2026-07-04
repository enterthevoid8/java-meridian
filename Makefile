# MERIDIAN — common workflows
.PHONY: run test up down logs clean demo

run:            ## Standalone mode: zero infrastructure, in-memory everything
	mvn spring-boot:run

test:           ## Unit + architecture + end-to-end tests (no infra needed)
	mvn test

up:             ## Full production topology: Postgres + Kafka + Redis + Prometheus
	docker compose up --build -d

down:           ## Tear down (keeps the pgdata volume)
	docker compose down

logs:           ## Follow the app container
	docker compose logs -f app

clean:
	mvn clean

demo:           ## Quick smoke: open two accounts and transfer between them
	@ID1=$$(curl -s -X POST localhost:8080/api/v1/accounts -H 'Content-Type: application/json' \
	  -d '{"currency":"USD","initialDeposit":100.00}' | grep -o '"id":"[^"]*' | cut -d'"' -f4); \
	ID2=$$(curl -s -X POST localhost:8080/api/v1/accounts -H 'Content-Type: application/json' \
	  -d '{"currency":"USD","initialDeposit":0}' | grep -o '"id":"[^"]*' | cut -d'"' -f4); \
	echo "alice=$$ID1  bob=$$ID2"; \
	curl -s -X POST localhost:8080/api/v1/transfers -H 'Content-Type: application/json' \
	  -d "{\"fromAccountId\":\"$$ID1\",\"toAccountId\":\"$$ID2\",\"amount\":30.00,\"currency\":\"USD\"}"; echo; \
	curl -s "localhost:8080/api/v1/accounts/$$ID1?consistency=strong"; echo; \
	curl -s "localhost:8080/api/v1/accounts/$$ID2?consistency=strong"; echo
