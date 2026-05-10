.PHONY: help fmt lint compile test it verify run docker-build clean

help:
	@echo "Targets:"
	@echo "  fmt           Format with spotless"
	@echo "  lint          Spotless check"
	@echo "  compile       Compile sources"
	@echo "  test          Unit tests"
	@echo "  it            Integration tests (testcontainers + localstack)"
	@echo "  verify        Full verify: lint + tests + IT + coverage gate"
	@echo "  run           Run app locally (requires localstack)"
	@echo "  docker-build  Build container image"
	@echo "  clean         mvn clean"

fmt:
	mvn -B spotless:apply

lint:
	mvn -B spotless:check

compile:
	mvn -B compile

test:
	mvn -B test

it:
	mvn -B verify -DskipUnitTests=false

verify:
	mvn -B verify

run:
	mvn -B spring-boot:run

docker-build:
	docker build -t say5/inventory-tracker:dev .

clean:
	mvn -B clean
