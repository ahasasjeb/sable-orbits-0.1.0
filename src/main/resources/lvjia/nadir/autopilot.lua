-- Five decisions per simulated second. Java supplies closest approaches,
-- the mass-limited flight controller, attitude servos and the camera.
-- Only this bundled program runs here. Player scripts live in CC's sandbox.
local mission, avoid, attitude, clearance, eta, available, distance, speed, acceleration = ...
if not available then mission = "orbit" end
local throttle, steer = 0, 0
if mission == "impact" then
    throttle = speed
elseif mission == "rendezvous" or mission == "waypoint" then
    throttle = math.min(speed, distance * 0.8, math.sqrt(distance * acceleration * 0.6))
end
-- Never evade the selected impact target. The navigator has already
-- excluded it, so unrelated debris still triggers a course correction.
if avoid and clearance < 0 and eta < 4 then
    steer = math.min(1, (0.4 - clearance) / (0.2 + eta * eta * acceleration * 0.25))
end
local damping = attitude == "free" and 0 or 5
local level = attitude == "level" or attitude == "track" or attitude == "point"
return mission, throttle, steer, damping, level
