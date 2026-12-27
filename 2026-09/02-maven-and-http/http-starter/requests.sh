#!/usr/bin/env bash

BASE_URL="${BASE_URL:-http://localhost:8080}"
ADMIN_USER="${APP_ADMIN_USERNAME:?Set APP_ADMIN_USERNAME}"
ADMIN_PASS="${APP_ADMIN_PASSWORD:?Set APP_ADMIN_PASSWORD}"
ADMIN_AUTH="${ADMIN_USER}:${ADMIN_PASS}"

curl -i -s "${BASE_URL}/ping"
curl -i -s "${BASE_URL}/cars"
curl -i -s "${BASE_URL}/auth/me"

curl -i -s -X POST "${BASE_URL}/auth/register" -H "Content-Type: application/json" -d '{"id":"usr-alice","username":"alice","password":"alice-password-1","role":"ADMIN"}'
curl -i -s -X POST "${BASE_URL}/auth/register" -H "Content-Type: application/json" -d '{"id":"usr-bob","username":"bob","password":"bob-password-1"}'
curl -i -s -X POST "${BASE_URL}/auth/register" -H "Content-Type: application/json" -d '{"username":"alice","password":"alice-password-1"}'
curl -i -s -X POST "${BASE_URL}/auth/register" -H "Content-Type: application/json" -d '{"username":"bad user","password":"secret123"}'
curl -i -s -X POST "${BASE_URL}/auth/register" -H "Content-Type: application/json" -d '{"username":"validuser","password":"123"}'

curl -i -s -u "alice:wrongpass" "${BASE_URL}/auth/me"
curl -i -s -u "alice:alice-password-1" "${BASE_URL}/auth/me"
curl -i -s -u "alice:alice-password-1" "${BASE_URL}/auth/users/usr-alice"
curl -i -s -u "bob:bob-password-1" "${BASE_URL}/auth/users/usr-alice"
curl -i -s -u "${ADMIN_AUTH}" "${BASE_URL}/auth/me"
curl -i -s -u "alice:alice-password-1" "${BASE_URL}/auth/users"
curl -i -s -u "${ADMIN_AUTH}" "${BASE_URL}/auth/users"

curl -i -s -u "alice:alice-password-1" -X POST "${BASE_URL}/cars" -H "Content-Type: application/json" -d '{"id":"car-forbidden","brand":"Skoda","model":"Octavia","plateNumber":"F111FF","productionYear":2022,"mileage":1000.0,"type":"ECONOMY"}'
curl -i -s -u "${ADMIN_AUTH}" -X POST "${BASE_URL}/cars" -H "Content-Type: application/json" -d '{"id":"car 123","brand":"Skoda","model":"Octavia","plateNumber":"B111BB","productionYear":2022,"mileage":1000.0,"type":"ECONOMY"}'
curl -i -s -u "${ADMIN_AUTH}" -X POST "${BASE_URL}/cars" -H "Content-Type: application/json" -d '{"id":"car-eco-1","brand":"Kia","model":"Rio","plateNumber":"A101AA","productionYear":2021,"mileage":45000.0,"type":"ECONOMY"}'
curl -i -s -u "${ADMIN_AUTH}" -X POST "${BASE_URL}/cars" -H "Content-Type: application/json" -d '{"id":"car-eco-2","brand":"Skoda","model":"Octavia","plateNumber":"E555EE","productionYear":2022,"mileage":10000.0,"type":"ECONOMY"}'
curl -i -s -u "${ADMIN_AUTH}" -X POST "${BASE_URL}/cars" -H "Content-Type: application/json" -d '{"id":"car-prem-1","brand":"Porsche","model":"Panamera","plateNumber":"P777PP","productionYear":2024,"mileage":5000.0,"type":"PREMIUM"}'
curl -i -s -u "${ADMIN_AUTH}" -X PUT "${BASE_URL}/cars/car-eco-2" -H "Content-Type: application/json" -d '{"model":"Octavia RS","mileage":12500.0}'
curl -i -s -u "alice:alice-password-1" -X PUT "${BASE_URL}/cars/car-eco-2" -H "Content-Type: application/json" -d '{"model":"Hacked"}'
curl -i -s -u "alice:alice-password-1" -X DELETE "${BASE_URL}/cars/car-eco-2"

curl -i -s -u "alice:alice-password-1" "${BASE_URL}/cars"
curl -i -s -u "alice:alice-password-1" "${BASE_URL}/cars?type=PREMIUM"
curl -i -s -u "alice:alice-password-1" "${BASE_URL}/cars?type=COMFORT"
curl -i -s -u "alice:alice-password-1" "${BASE_URL}/cars/car-not-found"

curl -i -s -u "alice:alice-password-1" -X POST "${BASE_URL}/drivers" -H "Content-Type: application/json" -d '{"id":"drv-esc","name":"Escalate","email":"esc@test.com","age":26,"experience":4,"hasDeposit":true}'
curl -i -s -u "alice:alice-password-1" -X POST "${BASE_URL}/drivers" -H "Content-Type: application/json" -d '{"id":"drv-alice","name":"Alice Brown","email":"alice@test.com","age":26,"experience":4}'
curl -i -s -u "bob:bob-password-1" -X POST "${BASE_URL}/drivers" -H "Content-Type: application/json" -d '{"id":"drv-bob","name":"Bob Senior","email":"bob@test.com","age":30,"experience":7}'
curl -i -s -u "alice:alice-password-1" -X PUT "${BASE_URL}/drivers/drv-alice/deposit" -H "Content-Type: application/json" -d '{"hasDeposit":true}'
curl -i -s -u "alice:alice-password-1" -X PUT "${BASE_URL}/drivers/drv-alice" -H "Content-Type: application/json" -d '{"hasDeposit":true}'
curl -i -s -u "alice:alice-password-1" -X PUT "${BASE_URL}/drivers/drv-alice/owner" -H "Content-Type: application/json" -d '{"userId":"usr-bob"}'
curl -i -s -u "${ADMIN_AUTH}" -X PUT "${BASE_URL}/drivers/drv-alice/owner" -H "Content-Type: application/json" -d '{"userId":"usr-bob"}'
curl -i -s -u "alice:alice-password-1" "${BASE_URL}/drivers"
curl -i -s -u "${ADMIN_AUTH}" "${BASE_URL}/drivers"
curl -i -s -u "alice:alice-password-1" "${BASE_URL}/drivers/drv-bob"
curl -i -s -u "alice:alice-password-1" -X PUT "${BASE_URL}/drivers/drv-bob" -H "Content-Type: application/json" -d '{"name":"Hacked Bob"}'
curl -i -s -u "alice:alice-password-1" -X DELETE "${BASE_URL}/drivers/drv-bob"

curl -i -s -u "alice:alice-password-1" -X POST "${BASE_URL}/cars/car-prem-1/rent" -H "Content-Type: application/json" -d '{"driverId":"drv-alice"}'
curl -i -s -u "alice:alice-password-1" -X POST "${BASE_URL}/rentals" -H "Content-Type: application/json" -d '{"id":"rent-alice-1","carId":"car-eco-1","driverId":"drv-alice"}'
curl -i -s -u "alice:alice-password-1" -X POST "${BASE_URL}/rentals/rent-alice-1/swap-car" -H "Content-Type: application/json" -d '{"newCarId":"car-prem-1"}'
curl -i -s -u "alice:alice-password-1" -X POST "${BASE_URL}/rentals/rent-alice-1/swap-car" -H "Content-Type: application/json" -d '{"newCarId":"car-eco-2"}'
curl -i -s -u "bob:bob-password-1" "${BASE_URL}/cars/car-eco-2"
curl -i -s -u "alice:alice-password-1" "${BASE_URL}/cars/car-eco-2"
curl -i -s -u "bob:bob-password-1" "${BASE_URL}/rentals"
curl -i -s -u "bob:bob-password-1" "${BASE_URL}/rentals/rent-alice-1"
curl -i -s -u "bob:bob-password-1" -X POST "${BASE_URL}/rentals/rent-alice-1/return" -H "Content-Type: application/json" -d '{"hours":2,"distance":50.0}'
curl -i -s -u "alice:alice-password-1" -X POST "${BASE_URL}/rentals/rent-alice-1/return" -H "Content-Type: application/json" -d '{"hours":2,"distance":50.0}'

curl -i -s -u "${ADMIN_AUTH}" -X PUT "${BASE_URL}/drivers/drv-bob/deposit" -H "Content-Type: application/json" -d '{"hasDeposit":true}'
curl -i -s -u "bob:bob-password-1" -X POST "${BASE_URL}/cars/car-prem-1/rent" -H "Content-Type: application/json" -d '{"driverId":"drv-bob"}'
curl -i -s -u "${ADMIN_AUTH}" "${BASE_URL}/rentals?active=true"
curl -i -s -u "bob:bob-password-1" -X POST "${BASE_URL}/cars/car-prem-1/return" -H "Content-Type: application/json" -d '{"hours":3,"distance":120.0}'

curl -i -s -u "${ADMIN_AUTH}" -X DELETE "${BASE_URL}/cars/car-eco-2"
curl -i -s -u "${ADMIN_AUTH}" -X POST "${BASE_URL}/cars" -H "Content-Type: application/json" -d '{"id":"car-temp","brand":"Lada","model":"Vesta","plateNumber":"T999TT","productionYear":2022,"mileage":10.0,"type":"ECONOMY"}'
curl -i -s -u "${ADMIN_AUTH}" -X DELETE "${BASE_URL}/cars/car-temp"
curl -i -s -u "${ADMIN_AUTH}" -X DELETE "${BASE_URL}/cars/car-temp"
