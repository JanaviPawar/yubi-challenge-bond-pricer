IMAGE := yubi-bond-pricer

.PHONY: run build test serve

run: build
	docker run --rm $(IMAGE)

build:
	docker build -t $(IMAGE) .

serve: build
	docker run --rm -p 8080:8080 $(IMAGE) server

test:
	mvn -q clean test
