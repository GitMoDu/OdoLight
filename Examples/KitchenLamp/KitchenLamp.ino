


#include <LightWsLighting.h>


LightWsLighting<10, 350> Lighting;


void setup()
{
	Lighting.Setup();

	Lighting.SetIllumination(4500, UINT16_MAX / 2);
}

void loop()
{

}
