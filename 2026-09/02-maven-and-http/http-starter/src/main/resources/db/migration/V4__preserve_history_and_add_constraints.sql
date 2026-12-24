alter table rentals drop constraint rentals_car_id_fkey;
alter table rentals drop constraint rentals_driver_id_fkey;
alter table rentals add constraint rentals_car_id_fkey foreign key (car_id) references cars (id) on delete restrict;
alter table rentals add constraint rentals_driver_id_fkey foreign key (driver_id) references drivers (id) on delete restrict;

alter table rentals add column version bigint not null default 0;
alter table rentals alter column started_at type timestamptz using started_at at time zone 'UTC';
alter table rentals alter column ended_at type timestamptz using ended_at at time zone 'UTC';

alter table drivers add constraint chk_drivers_age check (age >= 18);
alter table drivers add constraint chk_drivers_experience check (experience >= 0 and experience <= age - 16);
alter table drivers add constraint chk_drivers_rental_count check (rental_count >= 0);

alter table cars add constraint chk_cars_year check (production_year >= 1990);
alter table cars add constraint chk_cars_mileage check (mileage >= 0 and mileage < 'Infinity'::float8);
alter table cars add constraint chk_cars_status check (status in ('AVAILABLE', 'RENTED'));
alter table cars add constraint chk_cars_type check (car_type in ('ECONOMY', 'PREMIUM'));
alter table cars add constraint chk_cars_rental_state check ((status = 'RENTED' and driver_id is not null) or (status = 'AVAILABLE' and driver_id is null));

alter table rentals add constraint chk_rentals_hours check (hours is null or hours > 0);
alter table rentals add constraint chk_rentals_distance check (distance is null or (distance >= 0 and distance < 'Infinity'::float8));
alter table rentals add constraint chk_rentals_cost check (total_cost is null or (total_cost >= 0 and total_cost < 'Infinity'::float8));

create unique index uq_drivers_email_lower on drivers (lower(email));
create unique index uq_cars_plate_upper on cars (upper(plate_number));
create index idx_rentals_car_id on rentals (car_id);
create index idx_rentals_driver_id on rentals (driver_id);
create index idx_rentals_started_at on rentals (started_at desc);
