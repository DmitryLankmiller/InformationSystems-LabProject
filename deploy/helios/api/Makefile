JAVA ?= /usr/local/openjdk21/bin/java
PAYARA_PORT ?= 28080
PAYARA_METASPACE ?= 256m
RUSTFS_PORT ?=
RUSTFS_CONSOLE_PORT ?= 23010
DB_TUNNEL_PORT ?=
PROXY_PORT_FILE ?= $(HOME)/public_html/is/api/.payara-port

.PHONY: up
up:
	@umask 077; set -eu; \
	. ./.env; \
	mkdir -p ./rustfs-data; \
	if [ -n "$(RUSTFS_PORT)" ]; then S3_ENDPOINT="http://127.0.0.1:$(RUSTFS_PORT)"; fi; \
	if [ -n "$(DB_TUNNEL_PORT)" ]; then DB_HOST=127.0.0.1; DB_PORT="$(DB_TUNNEL_PORT)"; fi; \
	s3_address=$${S3_ENDPOINT#http://}; \
	s3_address=$${s3_address%/}; \
	s3_port=$${s3_address##*:}; \
	proxy_port_file="$(PROXY_PORT_FILE)"; \
	proxy_port_tmp=; published_port=; \
	rustfs_pid=; payara_pid=; \
	cleanup() { \
		if [ -n "$$proxy_port_tmp" ]; then rm -f "$$proxy_port_tmp"; fi; \
		if [ -n "$$published_port" ] && [ "$$(cat "$$proxy_port_file" 2>/dev/null || true)" = "$$published_port" ]; then \
			rm -f "$$proxy_port_file"; \
		fi; \
		for pid in "$$payara_pid" "$$rustfs_pid"; do \
			if [ -n "$$pid" ]; then \
				kill "$$pid" 2>/dev/null || true; \
				wait "$$pid" 2>/dev/null || true; \
			fi; \
		done; \
	}; \
	wait_ready() { \
		service=$$1; service_pid=$$2; service_port=$$3; health_url=$$4; attempts=0; \
		until sockstat -4 -l -p "$$service_port" | awk -v pid="$$service_pid" '$$3 == pid { bound = 1 } END { exit !bound }' \
			&& curl --noproxy '*' -fsS --max-time 1 "$$health_url" >/dev/null 2>&1; do \
			if ! kill -0 "$$service_pid" 2>/dev/null || [ "$$attempts" -ge 60 ]; then \
				printf '%s failed to become ready on port %s.\n' "$$service" "$$service_port" >&2; \
				return 1; \
			fi; \
			attempts=$$((attempts + 1)); \
			sleep 1; \
		done; \
	}; \
	trap cleanup 0; \
	trap 'exit 130' INT; \
	trap 'exit 143' TERM; \
	trap 'exit 129' HUP; \
	RUSTFS_ACCESS_KEY="$$S3_ACCESS_KEY" \
	RUSTFS_SECRET_KEY="$$S3_SECRET_KEY" \
	RUSTFS_REGION="$$S3_REGION" \
	RUSTFS_CONSOLE_ENABLE=true \
	RUSTFS_CONSOLE_ADDRESS=127.0.0.1:$(RUSTFS_CONSOLE_PORT) \
		./bin/rustfs --address "$$s3_address" "$$PWD/rustfs-data" > rustfs.log 2>&1 & \
	rustfs_pid=$$!; \
	wait_ready RustFS "$$rustfs_pid" "$$s3_port" "$${S3_ENDPOINT%/}/health/ready" || { printf '%s\n' 'See rustfs.log.' >&2; exit 1; }; \
	export DB_HOST DB_PORT DB_NAME DB_USER DB_PASSWORD L2_CACHE_LOGGING JWT_SECRET; \
	export S3_ENDPOINT S3_REGION S3_BUCKET S3_ACCESS_KEY S3_SECRET_KEY; \
	_JAVA_OPTIONS="$${_JAVA_OPTIONS:-} -Xmx512m -XX:MaxMetaspaceSize=$(PAYARA_METASPACE)" \
	"$(JAVA)" -Xms64m -jar payara-micro.jar \
		--nohazelcast --port $(PAYARA_PORT) --addlibs ./payara-libs \
		--postbootcommandfile ./payara-boot/prepare-jdbc-connection.txt \
		--deploy ./city-manager.war --contextroot "" & \
	payara_pid=$$!; \
	wait_ready Payara "$$payara_pid" "$(PAYARA_PORT)" "http://127.0.0.1:$(PAYARA_PORT)/api/health/check"; \
	proxy_port_tmp=$$(mktemp "$$proxy_port_file.XXXXXX"); \
	printf '%s\n' "$(PAYARA_PORT)" > "$$proxy_port_tmp"; \
	chmod 644 "$$proxy_port_tmp"; \
	mv -f "$$proxy_port_tmp" "$$proxy_port_file"; \
	published_port="$(PAYARA_PORT)"; \
	printf 'Payara ready on %s. RustFS PID %s, API on %s, console on %s.\n' "$$published_port" "$$rustfs_pid" "$$s3_port" "$(RUSTFS_CONSOLE_PORT)"; \
	wait "$$payara_pid"
