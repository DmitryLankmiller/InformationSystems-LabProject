up:
	/usr/local/openjdk21/bin/java -jar payara-micro.jar \
	--nohazelcast \
	--port 28080 \
	--addlibs ./payara-libs \
	--postbootcommandfile ./payara-boot/prepare-jdbc-connection.txt \
	--deploy ./city-manager.war \
	--contextroot ""
