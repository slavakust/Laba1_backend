#!/usr/bin/env bash

BASE_URL="http://localhost:8080"

curl -i -s "${BASE_URL}/ping"
curl -i -s "${BASE_URL}/cars"
curl -i -s "${BASE_URL}/auth/me"

curl -i -s -X POST "${BASE_URL}/auth/register" -H "Content-Type: application/json" -d '{"id":"usr-charlie","username":"charlie","password":"secret123","role":"ADMIN"}'
curl -i -s -X POST "${BASE_URL}/auth/register" -H "Content-Type: application/json" -d '{"username":"charlie","password":"secret123"}'
curl -i -s -X POST "${BASE_URL}/auth/register" -H "Content-Type: application/json" -d '{"username":"bad user","password":"secret123"}'
curl -i -s -X POST "${BASE_URL}/auth/register" -H "Content-Type: application/json" -d '{"username":"validuser","password":"123"}'

curl -i -s -u "charlie:wrongpass" "${BASE_URL}/auth/me"
curl -i -s -u "charlie:secret123" "${BASE_URL}/auth/me"
curl -i -s -u "charlie:secret123" "${BASE_URL}/auth/users/usr-charlie"
curl -i -s -u "bob:bob123" "${BASE_URL}/auth/users/usr-charlie"
curl -i -s -u "admin:admin123" "${BASE_URL}/auth/me"
curl -i -s -u "charlie:secret123" "${BASE_URL}/auth/users"
curl -i -s -u "admin:admin123" "${BASE_URL}/auth/users"

curl -i -s -u "charlie:secret123" -X POST "${BASE_URL}/cars" -H "Content-Type: application/json" -d '{"id":"car-forbidden","brand":"Skoda","model":"Octavia","plateNumber":"F111FF","productionYear":2022,"mileage":1000.0,"type":"ECONOMY"}'
curl -i -s -u "admin:admin123" -X POST "${BASE_URL}/cars" -H "Content-Type: application/json" -d '{"id":"car 123","brand":"Skoda","model":"Octavia","plateNumber":"B111BB","productionYear":2022,"mileage":1000.0,"type":"ECONOMY"}'
curl -i -s -u "admin:admin123" -X POST "${BASE_URL}/cars" -H "Content-Type: application/json" -d '{"id":"car-test-1","brand":"Skoda","model":"Octavia","plateNumber":"E555EE","productionYear":2022,"mileage":10000.0,"type":"ECONOMY"}'
curl -i -s -u "admin:admin123" -X PUT "${BASE_URL}/cars/car-test-1" -H "Content-Type: application/json" -d '{"model":"Octavia RS","mileage":12500.0}'
curl -i -s -u "charlie:secret123" -X PUT "${BASE_URL}/cars/car-test-1" -H "Content-Type: application/json" -d '{"model":"Hacked"}'
curl -i -s -u "charlie:secret123" -X DELETE "${BASE_URL}/cars/car-test-1"

curl -i -s -u "charlie:secret123" "${BASE_URL}/cars"
curl -i -s -u "charlie:secret123" "${BASE_URL}/cars?type=PREMIUM"
curl -i -s -u "charlie:secret123" "${BASE_URL}/cars?type=COMFORT"
curl -i -s -u "charlie:secret123" "${BASE_URL}/cars/car-not-found"

curl -i -s -u "charlie:secret123" -X POST "${BASE_URL}/drivers" -H "Content-Type: application/json" -d '{"id":"drv-charlie","name":"Charlie Brown","email":"charlie@test.com","age":26,"experience":4,"hasDeposit":true}'
curl -i -s -u "charlie:secret123" "${BASE_URL}/drivers"
curl -i -s -u "admin:admin123" "${BASE_URL}/drivers"
curl -i -s -u "charlie:secret123" "${BASE_URL}/drivers/drv-2"
curl -i -s -u "charlie:secret123" -X PUT "${BASE_URL}/drivers/drv-2" -H "Content-Type: application/json" -d '{"name":"Hacked Bob"}'
curl -i -s -u "charlie:secret123" -X DELETE "${BASE_URL}/drivers/drv-2"

curl -i -s -u "charlie:secret123" -X POST "${BASE_URL}/cars/car-prem-1/rent" -H "Content-Type: application/json" -d '{"driverId":"drv-2"}'
curl -i -s -u "charlie:secret123" -X POST "${BASE_URL}/rentals" -H "Content-Type: application/json" -d '{"id":"rent-charlie-1","carId":"car-eco-1","driverId":"drv-charlie"}'
curl -i -s -u "bob:bob123" "${BASE_URL}/cars/car-eco-1"
curl -i -s -u "charlie:secret123" "${BASE_URL}/cars/car-eco-1"
curl -i -s -u "bob:bob123" "${BASE_URL}/rentals"
curl -i -s -u "bob:bob123" "${BASE_URL}/rentals/rent-charlie-1"
curl -i -s -u "bob:bob123" -X POST "${BASE_URL}/rentals/rent-charlie-1/return" -H "Content-Type: application/json" -d '{"hours":2,"distance":50.0}'
curl -i -s -u "bob:bob123" -X POST "${BASE_URL}/cars/car-eco-1/return" -H "Content-Type: application/json" -d '{"hours":2,"distance":50.0}'
curl -i -s -u "charlie:secret123" -X POST "${BASE_URL}/rentals/rent-charlie-1/return" -H "Content-Type: application/json" -d '{"hours":2,"distance":50.0}'

curl -i -s -u "bob:bob123" -X POST "${BASE_URL}/cars/car-prem-1/rent" -H "Content-Type: application/json" -d '{"driverId":"drv-2"}'
curl -i -s -u "admin:admin123" "${BASE_URL}/rentals?active=true"
curl -i -s -u "bob:bob123" -X POST "${BASE_URL}/cars/car-prem-1/return" -H "Content-Type: application/json" -d '{"hours":3,"distance":120.0}'

curl -i -s -u "charlie:secret123" -X DELETE "${BASE_URL}/drivers/drv-charlie"
curl -i -s -u "admin:admin123" -X DELETE "${BASE_URL}/cars/car-test-1"
curl -i -s -u "admin:admin123" -X DELETE "${BASE_URL}/cars/car-test-1"
